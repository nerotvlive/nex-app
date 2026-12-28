<script setup lang="ts">
import {getLogger} from "../assets/zyneon/scripts/logger.ts";
import SkinEditor from "../components/skineditor/SkinEditor.vue";
import SkinViewer3D from "../components/skineditor/SkinViewer3D.vue";
import SkinThumbnail from "../components/skineditor/SkinThumbnail.vue";
import type {SkinCharacter, SkinModel, SkinOutfit, SkinSource} from "../assets/zyneon/scripts/skineditor";
import {setWebSkinEditorOpener} from "../assets/zyneon/scripts/skineditor/bridge.ts";
import {useTabTitle} from "../assets/zyneon/scripts/tabs.ts";
import {applyPlayerSkin, hdOutfitSize, canOpenLibraryFolders, canUploadSkin, capeThumbnail, canUseLibraryFiles, fetchPlayerCapes, type PlayerCape, type PlayerSkinState, createCharacter, createOutfitFrom, deleteEntry, editOutfits, importOutfit, isLinkedOutfit, loadLibrary, loadPlayerSkin, openLibraryFolder, openSkinFile, openSkinFolder, outfitNameOf, outfitSource, outfitTarget, outfitThumbnail, rememberCharacterNames, renameEntry, renameOutfit, savePlayerSkin, uuidKey, wearOutfit} from "../assets/zyneon/scripts/skineditor";
import {computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch} from "vue";
import {usePageQuery} from "../assets/zyneon/scripts/pageQuery";
import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
import ModalDialog from "../components/shared/desktopelements/ModalDialog.vue";
import {useI18n} from "vue-i18n";
import {
  isApp,
  openExternal,
  requestAuthStatus,
  useAuthenticationStatus,
  WindowControls
} from "../assets/zyneon/scripts";
import AccountManagerCard from "../components/shared/desktopelements/AccountManagerCard.vue";
import SkinFace from "../components/shared/desktopelements/SkinFace.vue";
const { t } = useI18n();
const view = ref("library");

useTabTitle(() => view.value === "editor" ? "Skin Editor" : null, () => view.value === "editor" ? "icon-paintbrush" : null);
const skinSource = ref<SkinSource | null>(null);
const bundledSkins: string[] = [
  "/assets/zyneon/img/skins/Alex (Slim).nexskin",
  "/assets/zyneon/img/skins/Alex (Classic).nexskin",
  "/assets/zyneon/img/skins/Ari (Slim).nexskin",
  "/assets/zyneon/img/skins/Ari (Classic).nexskin",
  "/assets/zyneon/img/skins/Efe (Slim).nexskin",
  "/assets/zyneon/img/skins/Efe (Classic).nexskin",
  "/assets/zyneon/img/skins/Kai (Classic).nexskin",
  "/assets/zyneon/img/skins/Kai (Slim).nexskin",
  "/assets/zyneon/img/skins/Makena (Slim).nexskin",
  "/assets/zyneon/img/skins/Makena (Classic).nexskin",
  "/assets/zyneon/img/skins/Mark Mann (Classic).nexskin",
  "/assets/zyneon/img/skins/Mark Mann (Slim).nexskin",
  "/assets/zyneon/img/skins/Noor (Classic).nexskin",
  "/assets/zyneon/img/skins/Noor (Slim).nexskin",
  "/assets/zyneon/img/skins/Steve (Classic).nexskin",
  "/assets/zyneon/img/skins/Steve (Slim).nexskin",
  "/assets/zyneon/img/skins/Sunny (Classic).nexskin",
  "/assets/zyneon/img/skins/Sunny (Slim).nexskin",
  "/assets/zyneon/img/skins/Wilma Woman (Slim).nexskin",
  "/assets/zyneon/img/skins/Wilma Woman (Classic).nexskin",
  "/assets/zyneon/img/skins/Zuri (Classic).nexskin",
  "/assets/zyneon/img/skins/Zuri (Slim).nexskin"
];


const defaultSkin = "/assets/zyneon/img/skins/Mark Mann (Classic).nexskin";
const characters = ref<SkinCharacter[]>([]);
/** `false` until the library, the account and its skins are loaded for the first time, so the page doesn't change after it shows. */
const ready = ref(false);
const selectedCharacterId = ref<string | null>(null);
const selectedOutfitId = ref<string | null>(null);
const search = ref("");
const error = ref<string | null>(null);
const renaming = ref<{ path: string, value: string } | null>(null);
const confirmDelete = ref<{ path: string, name: string, character: boolean } | null>(null);
const account = ref<{ uuid: string, name: string } | null>(null);
const accountNames = ref<Record<string, string>>({});
const playerKey = computed(() => account.value ? uuidKey(account.value.uuid) : null);
const accountSkins = ref<Record<string, PlayerSkinState>>({});
const playerSkin = computed(() => playerKey.value ? accountSkins.value[playerKey.value] ?? null : null);
const currentOutfitId = ref<string | null>(null);
const capes = ref<PlayerCape[]>([]);
const capeImages = ref<Record<string, string>>({});
const selectedCapeId = ref<string | null>(null);
const activeCapeId = ref<string | null>(null);
const applying = ref(false);
const capeKey = computed(() => 'nexapp.neo.skins.cape.' + (playerKey.value ?? 'none'));
const libraryFiles = canUseLibraryFiles();
const libraryFolders = canOpenLibraryFolders();

const selectedCharacter = computed(() => characters.value.find(character => character.id === selectedCharacterId.value) ?? null);
const selectedOutfit = computed(() => selectedCharacter.value?.outfits.find(outfit => outfit.id === selectedOutfitId.value) ?? null);
const isPlayer = (character: SkinCharacter | null) => !!character && !!playerKey.value && character.uuid === playerKey.value;
const isAccount = (character: SkinCharacter | null) => !!character?.uuid && !isPlayer(character) && !!accountNames.value[character.uuid];
const libraryNames = (): Record<string, string> => Object.fromEntries(Object.values(accountSkins.value).map(skin => [skin.uuid, skin.name]));
const fallbackNames = (): Record<string, string> => playerKey.value && account.value ? {...accountNames.value, [playerKey.value]: account.value.name} : accountNames.value;
/** The arm model chosen with the buttons of the preview for the selected outfit, `null` while it shows its own. */
const modelChoice = ref<SkinModel | null>(null);
/** The arm model of the selected outfit itself, `null` while it is loading. */
const outfitModel = ref<SkinModel | null>(null);
/** `true` if the outfit is shown with another arm model than its own, applying it then uses that model. */
const modelChanged = computed(() => !!modelChoice.value && !!outfitModel.value && modelChoice.value !== outfitModel.value);
const canApply = computed(() => !!account.value && !!selectedOutfit.value && !applying.value && canUploadSkin() && (modelChanged.value || !(outfitTarget(selectedOutfit.value) === currentOutfitId.value && (!capes.value.length || selectedCapeId.value === activeCapeId.value))));
const viewerCape = computed(() => capes.value.find(cape => cape.id === selectedCapeId.value)?.bytes ?? null);
const capeName = (cape: PlayerCape) => cape.alias ?? t("pages.skins.capes.current");
const characterName = (character: SkinCharacter) => character.loose ? t("pages.skins.library.loose") : character.name;
const matches = (character: SkinCharacter) => {
  const query = search.value.trim().toLowerCase();
  return !query || characterName(character).toLowerCase().includes(query) || character.outfits.some(outfit => outfit.name.toLowerCase().includes(query));
};
const bundledCharacters = computed(() => characters.value.filter(character => character.bundled && matches(character)));
const savedCharacters = computed(() => characters.value.filter(character => !character.bundled && matches(character)));

const startMarquee = (event: MouseEvent) => {
  const element = (event.currentTarget as HTMLElement).querySelector<HTMLElement>('.skins-marquee');
  if (!element) return;
  const shift = element.scrollWidth - element.clientWidth;
  if (shift <= 0) return;
  element.style.setProperty('--marquee-shift', -shift + 'px');
  element.style.setProperty('--marquee-duration', Math.max(2, shift / 25 + 1.5) + 's');
  element.classList.add('scrolling');
};

const stopMarquee = (event: MouseEvent) => {
  (event.currentTarget as HTMLElement).querySelector('.skins-marquee')?.classList.remove('scrolling');
};

const report = (cause: unknown) => {
  getLogger('Skins').error(cause);
  error.value = String((cause as Error)?.message ?? cause);
};

const reload = async (characterId: string | null = selectedCharacterId.value, outfitPath: string | null = null) => {
  const previousOutfit = selectedOutfit.value;
  const names = libraryNames(), otherNames = fallbackNames();
  const library = await loadLibrary(bundledSkins, names, otherNames);
  void rememberCharacterNames(library, names, otherNames).catch(cause => getLogger('Skins').warn('Could not remember the account name', cause));
  for (const skin of Object.values(accountSkins.value)) {
    if (skin !== playerSkin.value) await applyPlayerSkin(library, skin, t("pages.skins.library.currentSkin"));
  }
  currentOutfitId.value = playerSkin.value ? await applyPlayerSkin(library, playerSkin.value, t("pages.skins.library.currentSkin")) : null;
  characters.value = library;
  const fallback = characters.value.find(entry => entry.outfits.some(outfit => outfit.source === defaultSkin));
  const character = characters.value.find(entry => entry.id === characterId || (!!outfitPath && entry.outfits.some(outfit => outfit.path === outfitPath))) ?? fallback ?? characters.value[0] ?? null;
  const outfit = character?.outfits.find(entry => (outfitPath && entry.path === outfitPath) || (!outfitPath && previousOutfit && (entry.id === previousOutfit.id || (!!previousOutfit.path && entry.path === previousOutfit.path))))
      ?? character?.outfits.find(entry => entry.source === defaultSkin) ?? null;
  selectCharacter(character, outfit);
};

/**
 * Selects the outfit that stands for the current skin of the account, after an outfit was applied with another arm
 * model: that skin isn't the selected file any more, it is a skin of its own (or another outfit with that model).
 */
const showCurrentOutfit = () => {
  const character = characters.value.find(entry => entry.outfits.some(outfit => outfit.id === currentOutfitId.value));
  const outfit = character?.outfits.find(entry => entry.id === currentOutfitId.value);
  if (character && outfit) selectCharacter(character, outfit);
};

const selectCharacter = (character: SkinCharacter | null, outfit: SkinOutfit | null = null) => {
  selectedCharacterId.value = character?.id ?? null;
  void selectOutfit(outfit ?? character?.outfits[0] ?? null);
};

const selectOutfit = async (outfit: SkinOutfit | null) => {
  selectedOutfitId.value = outfit?.id ?? null;
  modelChoice.value = null;
  outfitModel.value = null;
  if (!outfit) {
    skinSource.value = null;
    return;
  }
  try {
    const source = await outfitSource(outfit);
    if (selectedOutfitId.value === outfit.id) skinSource.value = source;
    const {model} = await outfitThumbnail(outfit);
    if (selectedOutfitId.value === outfit.id) outfitModel.value = model;
  } catch (cause) {
    report(cause);
  }
};

const run = async (action: () => Promise<unknown>) => {
  try {
    await action();
  } catch (cause) {
    report(cause);
  }
};

const startRename = async (path: string | null, value: string) => {
  if (!path) return;
  renaming.value = {path, value};
  await nextTick();
  const input = document.querySelector<HTMLInputElement>('.skins-rename');
  input?.focus();
  input?.select();
};

const commitRename = () => run(async () => {
  const entry = renaming.value;
  renaming.value = null;
  if (!entry || !entry.value.trim()) return;
  const character = selectedCharacter.value;
  if (!character) return;
  if (character.path === entry.path) {
    await reload(await renameEntry(entry.path, entry.value.trim()));
    return;
  }
  const outfit = character.outfits.find(item => item.path === entry.path);
  if (!outfit) return;
  await reload(null, await renameOutfit(character, outfit, entry.value.trim()));
});

const newCharacter = () => run(async () => {
  const path = await createCharacter(t("pages.skins.library.newCharacterName"));
  await reload(path);
  await startRename(path, selectedCharacter.value?.name ?? "");
});

const addOutfit = () => run(async () => {
  const character = selectedCharacter.value;
  if (!character) return;
  const file = await openSkinFile();
  if (!file) return;
  const path = await importOutfit(character, outfitNameOf(file.name.replace(/\.(png|nexskin)$/i, "")), file.bytes);
  await reload(null, path);
});

const createOutfit = () => run(async () => {
  const character = selectedCharacter.value;
  const outfit = selectedOutfit.value;
  if (!character) return;
  const name = outfit ? t("pages.skins.library.createdName", {name: outfit.name}) : t("pages.skins.library.newOutfit");
  const path = await createOutfitFrom(character, outfit, name, t("pages.skineditor.layers.defaultName", {number: 1}));
  await reload(null, path);
});

const askDelete = (path: string | null, name: string, character: boolean) => {
  if (path) confirmDelete.value = {path, name, character};
};

const remove = () => run(async () => {
  const entry = confirmDelete.value;
  confirmDelete.value = null;
  if (!entry) return;
  await deleteEntry(entry.path);
  await reload(entry.character && !selectedCharacter.value?.bundled ? null : selectedCharacterId.value);
});

const onConfirmKey = (event: KeyboardEvent) => {
  if (!confirmDelete.value) return;
  if (event.key === 'Escape') confirmDelete.value = null;
  else if (event.key === 'Enter') void remove();
  else return;
  event.preventDefault();
};

const selectCurrent = () => {
  const own = characters.value.find(entry => isPlayer(entry));
  const linked = own?.outfits.find(outfit => outfitTarget(outfit) === currentOutfitId.value);
  if (own && linked) return selectCharacter(own, linked);
  const character = characters.value.find(entry => entry.outfits.some(outfit => outfit.id === currentOutfitId.value));
  if (character) selectCharacter(character, character.outfits.find(outfit => outfit.id === currentOutfitId.value) ?? null);
};

let accountLoad = 0;
const loadAccountSkins = (select: boolean) => run(async () => {
  const load = ++accountLoad;
  const players = Object.entries(accountNames.value).map(([uuid, name]) => ({uuid, name}));
  if (account.value && !players.some(player => player.uuid === playerKey.value)) players.push(account.value);
  const skins = await Promise.all(players.map(player => loadPlayerSkin(player.name, player.uuid).catch(cause => {
    getLogger('Skins').warn('Could not load the skin of ' + player.name, cause);
    return null;
  })));
  if (load !== accountLoad) return;
  accountSkins.value = Object.fromEntries(skins.filter(skin => !!skin).map(skin => [skin.uuid, skin]));
  await reload();
  if (select) selectCurrent();
});

const confirmHd = ref<{ size: string } | null>(null);

const applySelected = () => run(async () => {
  const outfit = selectedOutfit.value;
  if (!outfit || !account.value || !canApply.value) return;
  const size = await hdOutfitSize(outfit);
  if (size) {
    confirmHd.value = {size: size.width + '×' + size.height};
    return;
  }
  await applyOutfit(false);
});

const applyHd = () => run(async () => {
  confirmHd.value = null;
  await applyOutfit(true);
});

const applyOutfit = async (shrink: boolean) => {
  const player = account.value;
  const outfit = selectedOutfit.value;
  if (!player || !outfit) return;
  applying.value = true;
  try {
    const cape = !capes.value.length ? {mode: 'keep' as const} : selectedCapeId.value ? {mode: 'set' as const, id: selectedCapeId.value} : {mode: 'hide' as const};
    const model = modelChanged.value ? modelChoice.value ?? undefined : undefined;
    const result = await wearOutfit(outfit, player, cape, shrink, model);
    if (account.value !== player) return;
    accountSkins.value = {...accountSkins.value, [result.skin.uuid]: result.skin};
    if (capes.value.length) {
      activeCapeId.value = result.capeId;
      for (const entry of capes.value) entry.active = entry.id === result.capeId;
    }
    await reload(selectedCharacterId.value);
    if (model) showCurrentOutfit();
  } finally {
    applying.value = false;
  }
};

const savePlayer = (outfit: SkinOutfit) => run(async () => {
  const skin = Object.values(accountSkins.value).find(entry => outfit.id.startsWith('live:' + entry.uuid + ':'));
  if (!skin) return;
  await reload(null, await savePlayerSkin(characters.value, skin));
});

const selectCape = (id: string | null) => {
  selectedCapeId.value = id;
  try {
    localStorage.setItem(capeKey.value, id ?? 'none');
  } catch {
    getLogger('Skins').warn('Could not remember the cape');
  }
};

const loadCapes = () => run(async () => {
  const player = account.value;
  if (!player) return;
  let owned: PlayerCape[];
  try {
    owned = await fetchPlayerCapes(player.uuid);
  } catch (cause) {
    getLogger('Skins').warn('Could not load the capes, Mojang may be limiting requests', cause);
    return;
  }
  if (account.value !== player) return;
  capes.value = owned;
  activeCapeId.value = owned.find(cape => cape.active)?.id ?? null;
  for (const cape of capes.value) capeImages.value[cape.id] = await capeThumbnail(cape.id, cape.bytes);
  let stored: string | null = null;
  try {
    stored = localStorage.getItem(capeKey.value);
  } catch {
    stored = null;
  }
  if (stored === 'none') selectedCapeId.value = null;
  else selectedCapeId.value = capes.value.find(cape => cape.id === stored)?.id ?? capes.value.find(cape => cape.active)?.id ?? null;
});

let accountCheck = false;
const refreshAccount = async () => {
  if (accountCheck) return;
  accountCheck = true;
  try {
    const status = await requestAuthStatus(true);
    const names: Record<string, string> = {};
    for (const [id, name] of Object.entries(status.byuuid ?? {})) {
      const key = uuidKey(id);
      if (key && name) names[key] = name;
    }
    const accountsChanged = JSON.stringify(Object.entries(names).sort()) !== JSON.stringify(Object.entries(accountNames.value).sort());
    accountNames.value = names;
    const active = status.authenticated && status.active?.uuid && status.active?.username && uuidKey(status.active.uuid) ? {uuid: status.active.uuid, name: status.active.username} : null;
    if (active?.uuid === account.value?.uuid && active?.name === account.value?.name) {
      if (accountsChanged) await loadAccountSkins(false);
      return;
    }
    account.value = active;
    capes.value = [];
    selectedCapeId.value = null;
    activeCapeId.value = null;
    await Promise.all([loadAccountSkins(true), loadCapes()]);
  } catch (cause) {
    getLogger('Skins').warn('Could not check the account', cause);
  } finally {
    accountCheck = false;
  }
};

const onFocus = () => {
  void reload().catch(report);
  void refreshAccount();
};

onMounted(async () => {
  if (isApp) setWebSkinEditorOpener(() => {
    view.value = "editor";
  });
  window.addEventListener('focus', onFocus);
  window.addEventListener('keydown', onConfirmKey);
  if (isApp) await refreshAccount();
  if (!characters.value.length) await run(() => reload());
  ready.value = true;
});

const authStatus = useAuthenticationStatus();
watch(() => JSON.stringify([authStatus.value.authenticated, authStatus.value.active?.uuid, authStatus.value.active?.username, authStatus.value.byuuid]), () => void refreshAccount());

/** The embedded editor, it is asked before it closes. */
const editorView = ref<InstanceType<typeof SkinEditor> | null>(null);

/** `true` while the editor asks whether it may close. */
const leaving = ref(false);

/** `true` while it asks because of a step back in the history, the address already shows the library then. */
const leavingByHistory = ref(false);

/**
 * Closes the editor and shows the library again. With unsaved changes the editor asks first.
 *
 * @returns `true` if the editor was closed
 */
const leaveEditor = async (): Promise<boolean> => {
  if (view.value !== "editor") return true;
  if (leaving.value) return false;
  leaving.value = true;
  try {
    if (!(await (editorView.value?.confirmLeave() ?? true))) return false;
    view.value = "library";
    void run(() => reload());
    return true;
  } finally {
    leaving.value = false;
  }
};

const closeEditor = () => void leaveEditor();

/**
 * The view (`library` or `editor`) lives in the address, so back and forward in the tab open and close the editor.
 * A step back that the editor refuses (unsaved changes, the user stays) goes forward to the editor again.
 */
usePageQuery({
  path: "/skins",
  read: () => ({view: leavingByHistory.value ? "library" : view.value}),
  apply: (state) => {
    if (state.view === "editor") {
      view.value = "editor";
    } else if (state.view === "library" && view.value === "editor" && !leaving.value) {
      leavingByHistory.value = true;
      void leaveEditor().finally(() => leavingByHistory.value = false);
    }
  }
});

onBeforeUnmount(() => {
  if (!isApp) setWebSkinEditorOpener(null);
  window.removeEventListener('focus', onFocus);
  window.removeEventListener('keydown', onConfirmKey);
});

onDeactivated(() => {
  window.removeEventListener('focus', onFocus);
  window.removeEventListener('keydown', onConfirmKey);
});

onActivated(() => {
  window.addEventListener('focus', onFocus);
  window.addEventListener('keydown', onConfirmKey);
});

const showAccountCard = ref(false);

/** The place in the header of the side menu that takes the pose and back buttons of the skin preview. */
const viewerControls = ref<HTMLElement | null>(null);

const isNative = isApp;

const openEditor = (type:boolean) => {
  if(type) {
    if(isNative) {
      view.value = "editor";
    } else {
      openExternal("/skins?view=editor");
    }
  } else {
    if(isNative) {
      WindowControls.openSecondaryFrame("/skineditor");
    } else {
      view.value = "editor";
    }
  }
}

</script>

<template>
  <div v-if="view === 'library' && !ready" class="flex w-full h-full items-center justify-center">
    <i class="icon-loader-circle animate-spin text-2xl opacity-60"></i>
  </div>
  <div class="flex w-full h-full" v-else-if="view === 'library'">
    <ModalDialog :draggable="false" @close="showAccountCard = false" v-if="showAccountCard" close-on-backdrop :title="t('pages.library.menu.accounts')">
      <AccountManagerCard compact/>
    </ModalDialog>
    <DesktopSideMenu class="h-full skins-menu active small zyn-ov-brighter" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
      <template #top>
        <div class="flex items-center">
          <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
            {{ t("pages.skins.title") }}
          </strong>
          <div ref="viewerControls" class="skins-viewer-controls"></div>
        </div>
      </template>
      <template #center>
        <div>
          <SkinViewer3D class="skins-viewer" :source="skinSource" :model="modelChoice ?? undefined" :cape="viewerCape" :controls-to="viewerControls" @update:model="value => modelChoice = value"/>
          <div v-if="selectedCharacter && selectedOutfit" class="skins-current">
            <strong class="zyn-foreground-alt truncate">{{ selectedCharacter.name }}</strong>
            <span class="truncate">{{ selectedOutfit.name }}</span>
          </div>
        </div>
        <div v-if="capes.length" class="skins-capes overflow-hidden overflow-y-auto min-h-40">
          <span class="skins-capes-title">{{ t("pages.skins.capes.title") }}</span>
          <div class="skins-capes-grid">
            <button class="skins-cape no-cape" :class="{'active': !selectedCapeId}" v-tooltip="t('pages.skins.capes.none')" @click="selectCape(null)"><i class="icon-x"></i></button>
            <button v-for="cape in capes" :key="cape.id" class="skins-cape" :class="{'active': cape.id === selectedCapeId}" v-tooltip="capeName(cape)" @click="selectCape(cape.id)">
              <img v-if="capeImages[cape.id]" :src="capeImages[cape.id]" alt="" draggable="false">
            </button>
          </div>
        </div>
      </template>
      <template #bottom>
        <div>
          <a v-if="account && canApply" class="zyn-btn compact grow accent" @click="applySelected">
            <i :class="applying ? 'icon-hourglass' : 'icon-luggage'"></i>
            <span class="grow">{{ t("pages.skins.menu.use") }}</span>
          </a>
          <div class="flex flex-col" style="margin-right: 0; border-top: 1px solid var(--zyn-ov-brighter-200);">
            <div class="flex gap-2 pt-2">
              <a class="zyn-btn darker compact flex-1" style="margin-right: 0;" @click="openEditor(false)">
                <i class="icon-palette"></i>
                <span class="grow">{{ t("pages.skins.menu.openEditor") }}</span>
              </a>
              <a class="zyn-btn darker compact" style="width: fit-content; margin-left: 0; padding: 0 0.667rem" v-tooltip="t(isNative ? 'pages.skins.menu.inlineEditor' : 'pages.skins.menu.openEditor')" @click="openEditor(true)">
                <i class="" :class="isNative ? 'icon-square-arrow-out-down-left' : 'icon-square-arrow-out-up-right'"></i>
              </a>
            </div>
            <button v-if="isApp" class="zyn-btn darker compact w-full" @click="showAccountCard = true">
              <SkinFace v-if="account" :size=24 :uuid="account.uuid" class="zyn-br-xs"/>
              <i v-else class="icon-circle-user"></i>
              <span v-if="account" class="grow">{{ account.name }}</span>
              <span v-else class="grow">{{ t("pages.library.menu.login") }}</span>
            </button>
          </div>
        </div>
      </template>
    </DesktopSideMenu>

    <div class="skins-content">
      <div v-if="error" class="skins-error mt-4 mx-4">
        <i class="icon-triangle-alert"></i>
        <span class="grow">{{ error }}</span>
        <button v-tooltip="t('tooltips.close')" @click="error = null"><i class="icon-x"></i></button>
      </div>

      <section v-if="selectedCharacter" class="skins-section border-b" style="border-bottom: 1px solid var(--zyn-ov-brighter-200);">
        <header class="skins-header">
          <input v-if="renaming && renaming.path === selectedCharacter.path" v-model="renaming.value" class="zyn-input skins-rename" spellcheck="false" @keydown.enter="commitRename" @keydown.escape="renaming = null" @blur="commitRename">
          <h2 v-else v-tooltip="selectedCharacter.bundled || selectedCharacter.loose || selectedCharacter.uuid ? '' : t('pages.skins.library.renameHint')" @dblclick="!selectedCharacter.bundled && !selectedCharacter.loose && !selectedCharacter.uuid && startRename(selectedCharacter.path, selectedCharacter.name)">{{ characterName(selectedCharacter) }}</h2>
          <span v-if="selectedCharacter.bundled" class="zyn-badge">{{ t("pages.skins.library.example") }}</span>
          <span v-if="isPlayer(selectedCharacter)" class="zyn-badge">{{ t("pages.skins.library.player") }}</span>
          <span v-else-if="isAccount(selectedCharacter)" class="zyn-badge">{{ t("pages.skins.library.account") }}</span>
          <div class="grow"></div>
          <template v-if="!selectedCharacter.bundled">
            <button v-if="selectedCharacter.outfits.some(outfit => outfit.path)" class="zyn-btn compact darker" v-tooltip="t('pages.skins.library.editCharacterHint')" @click="editOutfits(selectedCharacter.outfits)"><i class="icon-pencil"></i><span>{{ t("pages.skins.library.edit") }}</span></button>
            <button v-if="libraryFolders && (selectedCharacter.path || selectedCharacter.loose)" class="zyn-btn compact darker" v-tooltip="t('pages.skins.library.openFolder')" @click="selectedCharacter.path ? openLibraryFolder(selectedCharacter.path) : openSkinFolder()"><i class="icon-folder-open"></i></button>
            <button v-if="!selectedCharacter.loose && selectedCharacter.path" class="zyn-btn compact darker" v-tooltip="t('pages.skins.library.deleteCharacter')" @click="askDelete(selectedCharacter.path, selectedCharacter.name, true)"><i class="icon-trash-2"></i></button>
          </template>
        </header>
        <div class="skins-outfits">
          <div v-for="outfit in selectedCharacter.outfits" :key="outfit.id" class="skins-outfit" :class="{'active': outfit.id === selectedOutfitId, 'live': outfit.live}" @click="selectOutfit(outfit)" @mouseenter="startMarquee" @mouseleave="stopMarquee">
            <SkinThumbnail :outfit="outfit"/>
            <span v-if="(outfit.id === currentOutfitId && !outfit.live) || isLinkedOutfit(outfit)" class="zyn-badge skins-outfit-current">{{ t("pages.skins.library.current") }}</span>
            <input v-if="renaming && renaming.path === outfit.path" v-model="renaming.value" class="zyn-input skins-rename" spellcheck="false" @click.stop @keydown.enter="commitRename" @keydown.escape="renaming = null" @blur="commitRename">
            <span v-else class="skins-outfit-name skins-marquee" v-tooltip="outfit.bundled || outfit.live ? outfit.name : t('pages.skins.library.renameHint')" @dblclick.stop="!outfit.bundled && !outfit.live && startRename(outfit.path, outfit.name)"><span>{{ outfit.name }}</span></span>
            <div v-if="outfit.live && libraryFiles" class="skins-outfit-actions">
              <button v-tooltip="t('pages.skins.library.saveCurrentHint')" @click.stop="savePlayer(outfit)"><i class="icon-save"></i></button>
            </div>
            <div v-else-if="!outfit.bundled && !outfit.live" class="skins-outfit-actions">
              <button v-tooltip="t('pages.skins.library.edit')" @click.stop="editOutfits([outfit])"><i class="icon-pencil"></i></button>
              <button v-tooltip="t('pages.skins.library.deleteOutfit')" @click.stop="askDelete(outfit.path, outfit.name, false)"><i class="icon-trash-2"></i></button>
            </div>
          </div>
          <div v-if="libraryFiles && !selectedCharacter.loose" class="skins-outfit skins-add">
            <button v-tooltip="t('pages.skins.library.addOutfitHint')" @click="addOutfit"><i class="icon-upload"></i><span>{{ t("pages.skins.library.addOutfit") }}</span></button>
            <button v-tooltip="t(selectedOutfit ? 'pages.skins.library.createOutfitHint' : 'pages.skins.library.createEmptyOutfitHint')" @click="createOutfit"><i class="icon-plus"></i><span>{{ t("pages.skins.library.createOutfit") }}</span></button>
          </div>
        </div>
      </section>

      <div class="overflow-hidden overflow-y-scroll pb-3">
        <div class="skins-toolbar">
          <input v-model="search" type="text" class="zyn-btn darker compact outline-none skins-search" :placeholder="t('pages.skins.library.search')">
          <div class="grow"></div>
          <button v-if="libraryFiles" class="zyn-btn compact darker" @click="newCharacter"><i class="icon-user-plus"></i><span>{{ t("pages.skins.library.newCharacter") }}</span></button>
          <button v-if="libraryFolders" class="zyn-btn compact darker" v-tooltip="t('pages.skins.library.openSkinsFolder')" @click="openSkinFolder"><i class="icon-folder-open"></i></button>
        </div>

        <section v-for="group in [{id: 'saved', characters: savedCharacters}, {id: 'bundled', characters: bundledCharacters}]" :key="group.id" class="skins-section">
          <header class="skins-header">
            <h2>{{ t("pages.skins.library.groups." + group.id) }}</h2>
            <span class="skins-count">{{ group.characters.length }}</span>
          </header>
          <div v-if="group.characters.length" class="skins-grid">
            <button v-for="character in group.characters" :key="character.id" class="skins-character" :class="{'active': character.id === selectedCharacterId}" @click="selectCharacter(character)" @mouseenter="startMarquee" @mouseleave="stopMarquee">
              <SkinThumbnail :outfit="character.outfits[0] ?? null"/>
              <strong class="skins-marquee"><span>{{ characterName(character) }}</span></strong>
              <div class="skins-meta">
                <span>{{ t("pages.skins.library.outfitCount", {count: character.outfits.length}, character.outfits.length) }}</span>
                <span v-if="isPlayer(character)" class="zyn-badge">{{ t("pages.skins.library.player") }}</span>
              </div>
            </button>
          </div>
          <p v-else class="skins-empty">{{ t(group.id === 'saved' ? "pages.skins.library.emptySaved" : "pages.skins.library.emptySearch") }}</p>
        </section>
      </div>
    </div>
  </div>
  <ModalDialog v-if="confirmDelete" fixed :draggable="false" :closable="false" icon="icon-trash-2" :title="t(confirmDelete.character ? 'pages.skins.library.deleteCharacterTitle' : 'pages.skins.library.deleteOutfitTitle')" @close="confirmDelete = null">
    <p class="text-sm opacity-85">{{ t(confirmDelete.character ? "pages.skins.library.deleteCharacterText" : "pages.skins.library.deleteOutfitText", {name: confirmDelete.name}) }}</p>
    <template #footer>
      <button class="zyn-btn compact darker" @click="confirmDelete = null">{{ t("pages.skins.library.cancel") }}</button>
      <button class="zyn-btn compact danger" @click="remove"><i class="icon-trash-2"></i><span>{{ t("pages.skins.library.delete") }}</span></button>
    </template>
  </ModalDialog>
  <ModalDialog v-if="confirmHd" fixed :draggable="false" :closable="false" icon="icon-ratio" :title="t('pages.skins.library.hdTitle')" @close="confirmHd = null">
    <p class="text-sm opacity-85">{{ t("pages.skins.library.hdText", {size: confirmHd.size}) }}</p>
    <template #footer>
      <button class="zyn-btn compact darker" @click="confirmHd = null">{{ t("pages.skins.library.cancel") }}</button>
      <button class="zyn-btn compact accent" @click="applyHd"><span>{{ t("pages.skins.library.hdApply") }}</span></button>
    </template>
  </ModalDialog>
  <SkinEditor v-if="view === 'editor'" ref="editorView" back @back="closeEditor"/>
</template>

<style scoped>
/* The pose and back buttons sit in the header, so the preview keeps the size of its model and leaves the rest to the capes. */
.skins-viewer {
  height: 18.25rem;
}

.skins-viewer-controls {
  display: flex;
  flex: 1;
  justify-content: flex-end;
  min-width: 0;
  padding-right: 0.5rem;
}

.skins-current {
  display: flex;
  flex-direction: column;
  padding: 0 1rem 0.5rem;
  font-size: 0.8rem;
  line-height: 1.3;
  opacity: 0.85;
}

.skins-capes {
  display: flex;
  flex-direction: column;
  gap: 0.4rem;
  padding: 0.5rem 0.75rem;
  border-top: 1px solid var(--zyn-ov-brighter-200);
}

.skins-capes-title {
  font-size: 0.75rem;
  text-transform: uppercase;
  letter-spacing: 0.04em;
  opacity: 0.6;
}

.skins-capes-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 0.33rem;
}

.skins-cape {
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  border-radius: var(--zyn-br-sm);
  opacity: 0.5;
  border: 1px solid transparent;
  color: var(--zyn-foreground);
  cursor: pointer;
  transition: var(--zyn-transition);

  img {
    width: 100%;
    height: 100%;
    object-fit: contain;
    image-rendering: pixelated;
  }

  &:hover {
    opacity: 1;
    background: var(--zyn-ov-brighter-100);
  }

  &.no-cape {
    border-color: var(--zyn-ov-brighter-300);
  }

  &.active {
    opacity: 1;
    background: var(--zyn-ov-brighter-100);
    border-color: var(--zyn-ov-brighter-600);
  }
}

.skins-content {
  display: flex;
  flex-direction: column;
  width: 100%;
  min-width: 0;
  overflow-y: auto;
}

.skins-section {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 0 1rem;
}

.skins-header {
  display: flex;
  align-items: center;
  gap: 0.33rem;
  min-height: 2rem;
  padding: 1rem 0 0 0;

  h2 {
    font-size: 1.1rem;
    font-weight: 700;
    color: var(--zyn-foreground-alt);
  }

  .zyn-btn {
    margin: 0;
    width: fit-content;
    gap: 0.4rem;
  }
}

.skins-search {
  width: 14rem;
  margin: 0;
}

.skins-toolbar {
  display: flex;
  align-items: center;
  gap: 0.33rem;
  padding: 1rem 0.5rem 0 1rem;

  .zyn-btn {
    margin: 0;
    width: fit-content;
    gap: 0.4rem;
  }
}

.skins-count {
  font-size: 0.8rem;
  opacity: 0.6;
}

.skins-empty {
  font-size: 0.85rem;
  opacity: 0.6;
}




.skins-rename {
  padding: 0.1rem 0.4rem;
}


.skins-outfits {
  display: flex;
  gap: 0.5rem;
  overflow-x: auto;
  padding-bottom: 0.75rem;
}

.skins-outfit, .skins-character {
  position: relative;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 0.35rem;
  padding: 0.6rem;
  border-radius: var(--zyn-br-md);
  background: var(--zyn-ov-brighter-100);
  cursor: pointer;
  transition: var(--zyn-transition);

  &:hover {
    background: var(--zyn-ov-brighter-200);
  }

  &.active {
    background: var(--zyn-ov-brighter-300);
    border-color: var(--zyn-ov-brighter-400);
  }
}

.skins-outfit {
  flex: 0 0 7rem;
  font-size: 0.8rem;

  .skin-thumbnail {
    height: 7rem;
  }

  .skins-rename {
    width: 100%;
  }

  &:hover .skins-outfit-actions {
    opacity: 1;
  }
}

.skins-outfit.live .skins-outfit-actions,
.skins-outfit.zyn-gamepad-focus .skins-outfit-actions,
.skins-outfit.zyn-gamepad-within .skins-outfit-actions {
  opacity: 1;
}

.skins-outfit-current {
  position: absolute;
  top: 0.3rem;
  left: 0.3rem;
}

.skins-marquee {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;

  &.scrolling {
    text-overflow: clip;

    > span {
      display: inline-block;
      animation: skins-marquee var(--marquee-duration) ease-in-out infinite alternate;
    }
  }
}

@keyframes skins-marquee {
  0%, 15% {
    transform: translateX(0);
  }

  85%, 100% {
    transform: translateX(var(--marquee-shift));
  }
}

@media (prefers-reduced-motion: reduce) {
  .skins-marquee.scrolling > span {
    animation: none;
  }
}

.skins-outfit-actions {
  position: absolute;
  top: 0.3rem;
  right: 0.3rem;
  display: flex;
  flex-direction: column;
  gap: 0.2rem;
  opacity: 0;
  transition: var(--zyn-transition);

  button {
    width: 1.5rem;
    height: 1.5rem;
    border-radius: var(--zyn-br-sm);
    background: var(--zyn-ov-darker-300);
    font-size: 0.7rem;
    cursor: pointer;

    &:hover {
      background: var(--zyn-ov-brighter-300);
    }
  }
}

.skins-add {
  justify-content: stretch;
  gap: 0.4rem;
  padding: 0;
  background: none;
  border: none;
  cursor: default;

  &:hover {
    background: none;
  }

  button {
    flex: 1 1 0;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.3rem;
    width: 100%;
    padding: 0.4rem;
    border-radius: var(--zyn-br-md);
    background: var(--zyn-ov-brighter-100);
    font-size: 0.75rem;
    text-align: center;
    color: var(--zyn-foreground);
    cursor: pointer;
    transition: var(--zyn-transition);

    i {
      font-size: 1.1rem;
    }

    &:hover:not(:disabled) {
      background: var(--zyn-ov-brighter-200);
      color: var(--zyn-foreground-alt);
    }

    &:disabled {
      opacity: 0.4;
      cursor: default;
    }
  }
}

.skins-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, 8.5rem);
  gap: 0.75rem;
}

.skins-character {
  font-size: 0.8rem;

  .skin-thumbnail {
    height: 8rem;
  }

  strong {
    max-width: 100%;
    color: var(--zyn-foreground-alt);
    font-size: 0.9rem;
  }

}

.skins-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 0.35rem;
}

.skins-error {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.5rem 0.75rem;
  border-radius: var(--zyn-br-sm);
  background: color-mix(in srgb, var(--zyn-danger) 20%, transparent);
  border: 1px solid color-mix(in srgb, var(--zyn-danger) 45%, transparent);
  font-size: 0.85rem;

  button {
    cursor: pointer;
  }
}
</style>