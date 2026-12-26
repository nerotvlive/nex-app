<script setup lang="ts">
import {computed, provide, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {instanceMenu} from "../../../assets/zyneon/scripts/instanceMenu";
import {instanceSection, moveContentsTab, resetSection, showLog} from "../../../assets/zyneon/scripts/libraryState";
import {
  ContextMenu,
  type ContextMenuEntry, getApiStatus,
  IpcError,
  vContextMenu
} from "../../../assets/zyneon/scripts";
import {
  INSTANCE_LAUNCHER,
  launchInstance,
  type LaunchOptions,
  loaderNames,
  openInstanceFolder,
  refreshInstances,
  restartInstance,
  stopInstance,
  useInstanceImages,
  useInstances,
  useInstanceStates
} from "../../../assets/zyneon/scripts/instances";
import Badge from "../desktopelements/Badge.vue";
import {contentChanged} from "../../../assets/zyneon/scripts/content";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {checkPack, declineUpgrade, offeredUpgrade, packInfo, packRevision, updatePack, type PackLink} from "../../../assets/zyneon/scripts/packs";
import LibraryInstanceContents from "./LibraryInstanceContents.vue";
import LibraryInstanceLogs from "./console/LibraryInstanceLogs.vue";
import LibraryInstanceProblem, {type LocalProblem} from "./LibraryInstanceProblem.vue";
import {dismissInstanceProblem, instanceProblem, type GameProblem} from "../../../assets/zyneon/scripts/gameLogs";
import LibraryInstanceSettings from "./LibraryInstanceSettings.vue";

import {useDiscordState} from "../../../assets/zyneon/scripts/discord";

const props = withDefaults(
    defineProps<{
      instance?: string
    }>(),
    {
      instance: undefined
    }
)

const emit = defineEmits<{
  newInstance: [];
  seeInstances: [];
  deleted: [];
  renamed: [id: string];
  loginRequired: [];
}>();

const {t} = useI18n();
const {instances, loaded} = useInstances();
const {states, games, refresh} = useInstanceStates();

const selected = computed(() => instances.value.find(entry => entry.id === props.instance));

useDiscordState(() => selected.value?.name);
const state = computed(() => {
  if (!selected.value) {
    return undefined;
  }
  return states.value[selected.value.id];
});
const starting = ref(false);
/** What failed in the page itself, for example a refused start; newer than the problem of the backend. */
const localProblem = ref<LocalProblem | null>(null);

/** Why the last start or game failed, as the backend reports it. */
const problem = ref<GameProblem | null>(null);

/** Counts the problem requests, so an older answer doesn't win over a newer one. */
let problemRequest = 0;

/** Asks the backend why the last start or game of the instance failed. */
async function loadProblem() {
  const id = props.instance;
  if (!id) return;
  const request = ++problemRequest;
  try {
    const found = await instanceProblem(id);
    if (request === problemRequest && id === props.instance) problem.value = found;
  } catch {
    if (request === problemRequest) problem.value = null;
  }
}

/** Hides the shown problem; the problem of the backend is forgotten there too. */
async function dismissProblem() {
  localProblem.value = null;
  const id = props.instance;
  if (problem.value && id) {
    problem.value = null;
    await dismissInstanceProblem(id).catch(() => undefined);
  }
}

void loadProblem();

/**
 * @param reason what a call failed with
 * @returns the technical reason, `null` if there is none
 */
const reasonOf = (reason: unknown): string | null => reason instanceof Error && reason.message ? reason.message : null;
/** The shown part of the view; it goes back to the contents after a reload and when another instance is chosen. */
const view = instanceSection;

/** The pictures of the instance: chosen in the app, otherwise from its metadata. */
const images = useInstanceImages(() => selected.value);
const backgroundImage = computed(() => images.value.background);
const iconImage = computed(() => images.value.icon);
const thumbnailImage = computed(() => images.value.thumbnail);
/** The icon of the header: the icon of the instance, its thumbnail if it has none, `null` without either. */
const viewIcon = computed(() => iconImage.value ?? thumbnailImage.value);

/** The background of the header as a CSS value, `none` without an image. */
const headerBackground = computed(() =>
    backgroundImage.value ? `url("${backgroundImage.value}")` : "var(--zyn-background-body)"
);

/** What the instance was installed from, `null` if it isn't linked. */
const packLink = ref<PackLink | null>(null);
/** `true` while the pack is updated before a start. */
const updatingPack = ref(false);
/** @returns `true` while the modpack is updated or repaired, from this page or anywhere else */
const packBusy = computed(() => updatingPack.value || state.value === "UPDATING");
/** The start that waits for the answer whether to update first, `null` while nobody is asked. */
const askUpdate = ref<LaunchOptions | null>(null);

/** The upgrade to a newer Minecraft version that is offered: found by the last check and not declined. */
const upgrade = computed(() => selected.value ? offeredUpgrade(selected.value.id, packLink.value) : null);

/** What the upgrade question was opened for: the start that waits for it, or `null` if it came from the banner. */
const askUpgrade = ref<{ launch: LaunchOptions | null } | null>(null);

/** Doesn't offer the current upgrade again, until a newer one is found. */
function declineOffered() {
  const found = upgrade.value;
  if (found && selected.value) declineUpgrade(selected.value.id, found.versionId);
}

/**
 * Answers the upgrade question.
 *
 * @param switchVersion `true` to install the version for the newer Minecraft version
 */
function answerUpgrade(switchVersion: boolean) {
  const question = askUpgrade.value;
  askUpgrade.value = null;
  const found = upgrade.value;
  if (!question || !found) return;
  if (switchVersion) {
    void updateThenLaunch(question.launch, found.versionId);
    return;
  }
  if (question.launch) {
    declineOffered();
    launch({...question.launch, upgradeAsked: true});
  }
}

/** @returns `true` if the next start installs an update of the pack first, or asks for it */
const pendingUpdate = computed(() => selected.value?.autoUpdate !== false && !!packLink.value?.update && packLink.value.updateMode !== "background");

/** Loads the pack link and checks quietly for a newer version. */
async function loadPack(id: string) {
  try {
    const link = await packInfo(id);
    if (props.instance !== id) return;
    packLink.value = link;
    if (link) {
      const checked = await checkPack(id);
      if (props.instance === id) packLink.value = checked;
    }
  } catch {
    if (props.instance === id) packLink.value = null;
  }
}

watch(() => props.instance, id => {
  packLink.value = null;
  if (id) void loadPack(id);
}, {immediate: true});

watch(state, (now, before) => {
  if (before === "UPDATING" && now !== "UPDATING" && props.instance) {
    void refreshInstances();
    void loadPack(props.instance);
    contentChanged(props.instance);
  }
});

watch(packRevision, () => {
  if (props.instance) void loadPack(props.instance);
});

/**
 * Installs the found update of the pack, then starts the instance. A failed update doesn't stop the start.
 *
 * @param options   how the instance is started, `null` to only update
 * @param versionId the version to install, the found update without it
 */
async function updateThenLaunch(options: LaunchOptions | null, versionId?: string) {
  const instance = selected.value;
  if (!instance || updatingPack.value) return;
  updatingPack.value = true;
  try {
    await updatePack(instance.id, versionId);
    await refreshInstances();
  } catch (reason) {
    localProblem.value = {kind: "update", message: reasonOf(reason)};
  } finally {
    updatingPack.value = false;
    await loadPack(instance.id);
  }
  if (options) void runAction(() => launchInstance(instance.id, options));
}

/**
 * Answers the question whether to update before the start.
 *
 * @param update `true` to update first
 */
function answerUpdate(update: boolean) {
  const options = askUpdate.value;
  askUpdate.value = null;
  if (!options || !selected.value) return;
  if (update) {
    void updateThenLaunch(options);
  } else {
    const id = selected.value.id;
    void runAction(() => launchInstance(id, options));
  }
}

const busy = computed(() => starting.value || packBusy.value || state.value === "PREPARING" || state.value === "RUNNING");

/** `true` while a game of the instance runs, the play button stops it then. */
const running = computed(() => state.value === "RUNNING");

/** The numbers of the running games of the instance, ascending. */
const runningGames = computed(() => {
  if (!selected.value) {
    return [];
  }
  return games.value[selected.value.id] ?? [];
});

/** `true` while the play button can't be used: the game is being installed or a start or stop is under way. */
const playDisabled = computed(() => starting.value || packBusy.value || state.value === "PREPARING");

const playLabel = computed(() => {
  if (state.value === "RUNNING") {
    return runningGames.value.length > 1 ? t("pages.library.instance.stopAll") : t("pages.library.instance.running");
  }
  if (packBusy.value) {
    return t("pages.library.instance.updatingPack");
  }
  if (busy.value) {
    return t("pages.library.instance.preparing");
  }
  if (pendingUpdate.value && packLink.value?.updateMode !== "ask") {
    return t("pages.library.instance.playUpdate");
  }
  return t("pages.library.instance.play");
});

const playColor = computed(() => {
  if (state.value === "RUNNING") {
    return "zyn-bg-danger";
  }
  if (busy.value) {
    return "zyn-bg-warning";
  }
  return "zyn-bg-accent";
});

const playHoverColor = computed(() => {
  let color = "zyn-accent-alt";
  if (state.value === "RUNNING") {
    color = "zyn-danger-alt";
  } else if (busy.value) {
    color = "zyn-warning-alt";
  }
  return "var(--"+color+")"
});

const playBorder = computed(() => {
  if (state.value === "RUNNING") {
    return "1px solid var(--zyn-danger-alt)";
  }
  if (busy.value) {
    return "1px solid var(--zyn-warning-alt)";
  }
  return "1px solid var(--zyn-accent-alt)";
});

const playIcon = computed(() => {
  if (state.value === "RUNNING") {
    return "icon-square";
  }
  if (busy.value) {
    return "icon-hourglass";
  }
  if (pendingUpdate.value) {
    return "icon-circle-arrow-up";
  }
  return "icon-rocket";
});

/** The last start time changes when a game starts, so the details are loaded again; a failure is asked for. */
watch(state, (now, before) => {
  if (now !== before) {
    void refreshInstances();
    void loadProblem();
  }
});

/** The id the instance was just renamed to, the view stays open then. */
let renamedTo: string | null = null;

/**
 * Passes a new id on, so the library follows the renamed instance.
 *
 * @param id the new id
 */
function onRenamed(id: string) {
  renamedTo = id;
  emit("renamed", id);
}

watch(() => props.instance, (now, before) => {
  localProblem.value = null;
  problem.value = null;
  void loadProblem();
  if (now === renamedTo) {
    renamedTo = null;
    if (before && now) moveContentsTab(before, now);
    return;
  }
  renamedTo = null;
  resetSection(now ?? "");
});

/**
 * Runs a start, a restart or a stop and shows the outcome: a missing account opens the login, a conflict (the state
 * changed meanwhile) is ignored, anything else shows the launch error.
 *
 * @param action the call to the backend
 */
async function runAction(action: () => Promise<unknown>) {
  if (starting.value) return;
  starting.value = true;
  localProblem.value = null;
  problem.value = null;
  try {
    await action();
  } catch (reason) {
    if (reason instanceof IpcError && reason.status === 401) {
      emit("loginRequired");
    } else if (!(reason instanceof IpcError && reason.status === 409)) {
      localProblem.value = {kind: "launch", message: reasonOf(reason)};
    }
  } finally {
    starting.value = false;
    await refresh();
  }
}

/** Checks the account, then installs what is missing and starts the game. */
function launch(options: LaunchOptions = {}) {
  const instance = selected.value;
  if (!instance) return;
  if (!options.again && !options.upgradeAsked && upgrade.value && instance.autoUpdate !== false) {
    askUpgrade.value = {launch: options};
    return;
  }
  if (!options.again && pendingUpdate.value) {
    if (packLink.value?.updateMode === "ask") {
      askUpdate.value = options;
    } else {
      void updateThenLaunch(options);
    }
    return;
  }
  void runAction(() => launchInstance(instance.id, options));
}

provide(INSTANCE_LAUNCHER, {launch, busy});

/** Stops the running games and starts the instance again. */
function restart() {
  const instance = selected.value;
  if (!instance) return;
  void runAction(() => restartInstance(instance.id));
}

/**
 * Stops one or all running games of the instance.
 *
 * @param game the number of the game, all games without it
 */
function stop(game?: number) {
  const instance = selected.value;
  if (!instance) return;
  void runAction(() => stopInstance(instance.id, game));
}

/** The play button: starts the instance, or stops it while it runs. */
function play() {
  if (playDisabled.value) return;
  if (running.value) {
    stop();
  } else {
    launch();
  }
}

/** One entry per running game to stop just that game, only when more than one runs. */
function stopEntries(): ContextMenuEntry[] {
  if (runningGames.value.length < 2) {
    return [];
  }
  return runningGames.value.map(game => ({
    id: "stop-" + game,
    labelKey: "pages.library.instance.launchMenu.stop",
    labelParams: {game},
    icon: "icon-circle-stop",
    danger: true,
    action: () => stop(game)
  }));
}

/** The entries of the menu of the play button. */
const launchMenu = (): ContextMenuEntry[] => [
  {
    id: "again",
    labelKey: "pages.library.instance.launchMenu.again",
    icon: "icon-square-plus",
    visible: running.value,
    action: () => launch({again: true})
  },
  {
    id: "restart",
    labelKey: "pages.library.instance.launchMenu.restart",
    icon: "icon-rotate-cw",
    visible: running.value,
    action: restart
  },
  {separator: true},
  ...stopEntries(),
  {separator: true},
  {
    id: "defaults",
    labelKey: "pages.library.instance.launchMenu.defaults",
    icon: "icon-sliders-horizontal",
    action: () => launch({defaults: true, again: running.value})
  }
];

/** The entries of the play button in the right-click menu, none while the button is disabled. */
const playButtonMenu = (): ContextMenuEntry[] => playDisabled.value ? [] : launchMenu();

/**
 * Opens the menu of the play button below the arrow.
 *
 * @param event the click on the arrow
 */
function openLaunchMenu(event: MouseEvent) {
  if (playDisabled.value) return;
  const anchor = (event.currentTarget as HTMLElement).getBoundingClientRect();
  ContextMenu.openAt(anchor.left, anchor.bottom + 4, launchMenu());
}

/**
 * Opens the menu of the instance below the three-dot button.
 *
 * @param event the click on the button
 */
function openInstanceMenu(event: MouseEvent) {
  if (!selected.value) return;
  const anchor = (event.currentTarget as HTMLElement).getBoundingClientRect();
  ContextMenu.openAt(anchor.left, anchor.bottom + 4, instanceMenu(selected.value));
}

async function openFolder() {
  const instance = selected.value;
  if (!instance) return;
  try {
    await openInstanceFolder(instance.id);
  } catch (reason) {
    localProblem.value = {kind: "folder", message: reasonOf(reason)};
  }
}

</script>

<template>
  <div v-if="selected" class="flex flex-col w-full h-full overflow-hidden relative" style="isolation: isolate;">
    <div class="library-header p-4 relative">
      <div class="library-header-overlay"></div>
      <div class="library-header-content flex h-full">
        <button v-if="getApiStatus().dev" class="absolute zyn-btn compact ml-60 z-100" onclick="this.parentElement.parentElement.classList.toggle('compact')">
          <i class="icon-refresh-cw"/>
        </button>
        <div class="w-full max-w-[50%] flex flex-col">
          <div class="flex flex-col gap-2 justify-start items-start top-left grow">
            <div class="flex gap-2 justify-start items-center">
              <div class="icon w-12 h-12 shrink-0 zyn-br flex justify-center items-center text-3xl overflow-hidden">
                <i v-if="!viewIcon" class="icon-box opacity-50"></i>
                <img v-else :src="viewIcon" class="w-full h-full object-cover" alt="Instance icon">
              </div>
              <span class="flex flex-col">
                <strong class="truncate whitespace-nowrap">{{ selected.name }}</strong>
                <span class="text-sm opacity-85 truncate font-mono whitespace-nowrap id">ID: {{ selected.id }}</span>
              </span>
            </div>
          </div>
          <div class="flex gap-2 justify-start items-end opacity-85 whitespace-nowrap bottom-left">
            <Badge background="var(--zyn-background)" class="whitespace-nowrap">
              Minecraft {{ selected.minecraftVersion }}
            </Badge>
            <Badge v-if="selected.loader !== 'VANILLA'" background="var(--zyn-background)" class="whitespace-nowrap">
              {{ loaderNames[selected.loader] }} {{ selected.loaderVersion }}
            </Badge>
            <Badge background="var(--zyn-background)" class="whitespace-nowrap">
              {{ selected.version }}
            </Badge>
          </div>
        </div>
        <div class="flex flex-col grow right">
          <div class="flex gap-2 justify-end items-start grow top-right">
            <button class="zyn-btn compact transparent" v-tooltip="t('pages.library.menu.instance.more')" :aria-label="t('pages.library.menu.instance.more')" @click="openInstanceMenu"><i class="icon-ellipsis"/></button>
            <button class="zyn-btn transparent compact" v-tooltip="t('pages.library.instance.folder')" :aria-label="t('pages.library.instance.folder')" @click="openFolder">
              <i class="icon-folder-open"/>
            </button>
            <div class="zyn-segmented">
              <button :class="{active: view === 'contents'}" @click="view = 'contents'" v-tooltip="t('pages.library.instance.overview')">
                <i class="icon-layout-grid"/>
              </button>
              <button :class="{active: view === 'logs'}" @click="view = 'logs'" v-tooltip="t('pages.library.instance.logs')">
                <i class="icon-terminal"/>
              </button>
              <button :class="{active: view === 'settings'}" @click="view = 'settings'" v-tooltip="t('pages.library.instance.settings')">
                <i class="icon-settings"/>
              </button>
            </div>
          </div>
          <div class="flex gap-2 justify-end items-end bottom-right">
            <div class="zyn-playbutton whitespace-nowrap zyn-br-md" :class="playColor" v-context-menu="playButtonMenu">
              <button class="zyn-playbutton-left" :disabled="playDisabled" @click="play" :class="playColor">
                <i :class="playIcon"></i>
                <span>{{ playLabel }}</span>
              </button>
              <button class="zyn-playbutton-right" :class="playColor" :disabled="playDisabled" :aria-label="t('pages.library.instance.launchMenu.more')" v-tooltip="t('pages.library.instance.launchMenu.more')" @click="openLaunchMenu">
                <i class="icon-chevron-down"></i>
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>


    <div v-if="upgrade && !packBusy" class="upgrade-banner flex items-center gap-3 px-4 py-2" role="status">
      <i class="icon-sparkles"></i>
      <span class="flex flex-col grow min-w-0"><strong class="text-sm truncate">{{ t('pages.library.instance.upgradeBanner.title', {minecraft: upgrade.minecraftVersion}) }}</strong><span class="text-xs opacity-70 truncate">{{ t('pages.library.instance.upgradeBanner.text', {name: packLink?.title ?? selected.name, version: upgrade.versionNumber, minecraft: upgrade.minecraftVersion}) }}</span></span>
      <button type="button" class="zyn-btn compact accent shrink-0" :disabled="busy" @click="askUpgrade = {launch: null}"><i class="icon-circle-arrow-out-up-right"></i>{{ t('pages.library.instance.pack.upgradeNow') }}</button>
      <button type="button" class="zyn-btn compact transparent shrink-0" v-tooltip="t('pages.library.instance.upgradeBanner.dismiss')" :aria-label="t('pages.library.instance.upgradeBanner.dismiss')" @click="declineOffered"><i class="icon-x"></i></button>
    </div>

    <div v-if="packBusy" class="pack-updating-overlay zyn-blur flex flex-col items-center justify-center gap-3 text-center p-6" role="status" aria-live="polite">
      <i class="icon-refresh-cw pack-updating-spin text-3xl"></i>
      <strong>{{ t('pages.library.instance.packUpdating.title') }}</strong>
      <span class="text-sm opacity-70">{{ t('pages.library.instance.packUpdating.text') }}</span>
    </div>

    <LibraryInstanceProblem v-if="localProblem || problem" :problem="problem" :local="localProblem" :busy="state === 'PREPARING' || state === 'RUNNING' || starting" @retry="launch()" @dismiss="dismissProblem" @show-log="session => showLog({instance: selected!.id, session})" @show-file="path => showLog({instance: selected!.id, path})"/>


    <!--OVERVIEW + CONTENTS-->
    <LibraryInstanceContents v-if="view === 'contents'" :instance="selected.id"/>

    <!--//LOGS-->
    <LibraryInstanceLogs v-if="view === 'logs'" :instance="selected.id"/>

    <!--//SETTINGS-->
    <LibraryInstanceSettings v-if="view === 'settings'" :instance="selected.id" @deleted="emit('deleted')" @renamed="onRenamed"/>
    <ModalDialog v-if="askUpgrade && upgrade" icon="icon-circle-arrow-out-up-right" :title="t('pages.library.instance.pack.upgradeTitle')" width="min(30rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="askUpgrade = null">
      <p class="py-2">{{ t('pages.library.instance.pack.upgradeMessage', {name: packLink?.title ?? selected.name, version: upgrade.versionNumber, minecraft: upgrade.minecraftVersion, current: selected.minecraftVersion}) }}</p>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" @click="askUpgrade.launch ? answerUpgrade(false) : (askUpgrade = null)">{{ askUpgrade.launch ? t('pages.library.instance.upgradeBanner.stayAndPlay', {minecraft: selected.minecraftVersion}) : t('pages.library.instance.pack.upgradeCancel') }}</button>
          <button type="button" class="zyn-btn compact accent" @click="answerUpgrade(true)"><i class="icon-circle-arrow-out-up-right"></i>{{ askUpgrade.launch ? t('pages.library.instance.upgradeBanner.switchAndPlay') : t('pages.library.instance.pack.upgradeNow') }}</button>
        </div>
      </template>
    </ModalDialog>
    <ModalDialog v-if="askUpdate && packLink?.update" icon="icon-circle-arrow-up" :title="t('pages.library.instance.askUpdate.title')" width="min(28rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="askUpdate = null">
      <p class="py-2">{{ t('pages.library.instance.askUpdate.message', {name: packLink.title, version: packLink.update.versionNumber}) }}</p>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" @click="answerUpdate(false)">{{ t('pages.library.instance.askUpdate.skip') }}</button>
          <button type="button" class="zyn-btn compact accent" @click="answerUpdate(true)"><i class="icon-circle-arrow-up"></i>{{ t('pages.library.instance.askUpdate.update') }}</button>
        </div>
      </template>
    </ModalDialog>
  </div>

  <div v-else-if="loaded" class="flex flex-col justify-center items-center h-full p-4 text-center">
    <strong>{{ t("pages.library.instance.noInstance.title") }}</strong>
    <p>{{ t("pages.library.instance.noInstance.description") }}</p>
    <br>
    <div class="flex gap-2">
      <button class="zyn-btn accent" @click="emit('newInstance')">
        <i class="icon-plus mr-1"/>
        <span>{{ t("pages.library.menu.add") }}</span>
      </button>
      <button class="zyn-btn" @click="emit('seeInstances')">
        <i class="icon-list mr-1"/>
        <span>{{ t("pages.library.instance.noInstance.list") }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.pack-updating-overlay {
  position: absolute;
  inset: 0;
  z-index: 20;
  background: color-mix(in srgb, var(--zyn-background) 55%, transparent);
  --zyn-blur-tint: grayscale(1);
  cursor: progress;
}

.pack-updating-spin {
  display: inline-block;
  animation: pack-updating-spin 1s linear infinite;
}

@keyframes pack-updating-spin {
  to {
    transform: rotate(360deg);
  }
}

.upgrade-banner {
  background: color-mix(in srgb, var(--zyn-accent) 18%, transparent);
  border-bottom: 1px solid color-mix(in srgb, var(--zyn-accent) 40%, transparent);
  border-top: 1px solid color-mix(in srgb, var(--zyn-accent) 40%, transparent);
}

.upgrade-banner > .icon-sparkles {
  color: var(--zyn-accent-alt);
  font-size: 1.1rem;
}

.library-header {
  background: v-bind(headerBackground) center;
  background-size: cover;
  border-bottom-color: var(--zyn-border);
  isolation: isolate;
  min-height: 10rem;
  height: 10rem;
  max-height: 10rem;

  .library-header-overlay {
    position: absolute;
    top: 0;
    left: 0;
    bottom: 0;
    right: 0;
    background: var(--zyn-background);
    opacity: 0.3;
    z-index: 0;
  }

  .library-header-content {
    position: absolute;
    bottom: 0; top: 0; left: 0; right: 0;
    padding: 1rem;
    z-index: 100;
  }

  &.compact {
    min-height: 4rem;
    height: 4rem;
    max-height: 4rem;

    .top-left {
      transform: translateX(-0.5rem) translateY(-0.5rem);
      .id {
        opacity: 0;
      }
    }

    .bottom-left {
      transform: translateX(3rem) translateY(-1.9rem);
    }

    .right {
      flex-direction: row;
      gap: 0.5rem;
      align-items: center;
      justify-content: end;

      .top-right {
        background: var(--zyn-background-brightest);
        padding: 0.2rem 0.3rem;
        border-radius: var(--zyn-br-md);
        max-width: fit-content;
      }

      .bottom-right {
        .zyn-playbutton {
          box-shadow: none;
        }
      }
    }
  }
}

.library-segment {
  overflow-y: auto;
}

.zyn-playbutton {
  transition: all 0.25s ease;
  box-shadow: 0 0 1rem #00000075;

  button {
    color: var(--zyn-foreground-alt);
    padding: 0.33rem;
    border: v-bind(playBorder);
    text-transform: uppercase;

    i {
      padding: 0 0.75rem;
      border-color: var(--zyn-foreground);
    }
    span {
      padding-right: 0.75rem;
    }

    &:hover {
      background: v-bind(playHoverColor);
      cursor: pointer;
    }

    &:disabled {
      background: unset;
      opacity: 0.7;
      cursor: not-allowed;
    }

    &.zyn-playbutton-left {
      border-right: none;
      border-radius: var(--zyn-br-md) 0 0 var(--zyn-br-md);
    }

    &.zyn-playbutton-right {
      border-radius: 0 var(--zyn-br-md) var(--zyn-br-md) 0;
      border-left: v-bind(playBorder);
      padding-left: 0;

      i {
        padding-left: 1.08rem;
      }
    }
  }

  &.zyn-bg-accent:hover {
    transition: all 0.5s ease;
    box-shadow: 0 0 0.5rem var(--zyn-accent);
  }

  &.zyn-bg-warning {
    transition: all 0.25s ease;
    box-shadow: 0 0 0.5rem var(--zyn-warning);
  }

  &.zyn-bg-danger {
    transition: all 0.25s ease;
    box-shadow: 0 0 0.5rem var(--zyn-danger);
  }
}

.icon {
  background: var(--zyn-ov-brighter-200);
}
</style>
