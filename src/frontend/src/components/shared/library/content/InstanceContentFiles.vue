<script setup lang="ts">
import {computed, onActivated, onBeforeUnmount, onMounted, ref, watch, inject} from "vue";
import {useI18n} from "vue-i18n";
import {useRouter} from "vue-router";
import {INSTANCE_SEARCH, updateInstance, useInstances} from "../../../../assets/zyneon/scripts/instances";
import {
  IpcError, type ProjectKind,
  rememberPreview,
  resourcePath,
  showOrOpenTab,
  type SourceRef
} from "../../../../assets/zyneon/scripts";
import {openExternal} from "../../../../assets/zyneon/scripts";
import {openTab} from "../../../../assets/zyneon/scripts";
import {
  SEARCH_SOURCES,
  type SearchSource,
} from "../../../../assets/zyneon/scripts";
import {checkContentUpdates, chooseContent, contentCounterpart, contentIcon, deleteContent, filterContent, formatSize, identifyContent, listContent, openContentFolder, setContentSource, setContentVersion, toggleContent, type ContentAdded, type ContentCounterpart, type ContentFile, type ContentFileKind, type ContentFileList, type ContentSource, contentChange} from "../../../../assets/zyneon/scripts/content";
import ContentVersionDialog from "./ContentVersionDialog.vue";
import ContentConfirmDialog from "./ContentConfirmDialog.vue";
import PackBlockedFiles from "../../install/PackBlockedFiles.vue";
import ModalDialog from "../../desktopelements/ModalDialog.vue";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
  /** The kind of content that is listed. */
  kind: ContentFileKind;
}>();

const {t} = useI18n();
const router = useRouter();
const {instances} = useInstances();

/** Opens the search inside the instance view, `undefined` outside of it. */
const openSearch = inject(INSTANCE_SEARCH, undefined);

/** The icon of the kind, for files without an icon. */
const KIND_ICONS: Record<ContentFileKind, string> = {mods: "icon-code-xml", resourcepacks: "icon-paintbrush", shaders: "icon-cloud-fog"};

/** The search category of the kind. */
const SEARCH_CATEGORIES: Record<ContentFileKind, string> = {mods: "mod", resourcepacks: "resourcepack", shaders: "shader"};

/** The folder of the kind in the game directory. */
const FOLDERS: Record<ContentFileKind, string> = {mods: "mods", resourcepacks: "resourcepacks", shaders: "shaderpacks"};

/** The listed files, `null` until they are loaded. */
const list = ref<ContentFileList | null>(null);
/** The filter text. */
const filter = ref("");
/** `true` while the files are looked up on the platforms. */
const identifying = ref(false);
/** `true` while updates are checked. */
const checking = ref(false);
/** `true` while files are added. */
const adding = ref(false);
/** File names with a running action. */
const busy = ref<Set<string>>(new Set());
/** The last message for the user, `null` without one. */
const notice = ref<{ text: string; error: boolean } | null>(null);
/** The file whose versions are shown and the project on another platform, `null` while the dialog is closed. */
const versionsOf = ref<{ file: ContentFile; project: ContentCounterpart | null } | null>(null);
/** The file that is about to be deleted, `null` while nothing is asked. */
const deleting = ref<ContentFile | null>(null);
/** Icons the files brought, by SHA-1. */
const localIcons = ref<Record<string, string | null>>({});
/** Counts the loads, so a late answer for another instance or kind is dropped. */
let generation = 0;

/** @returns `true` for the mods of an instance that isn't changeable: they can only be looked at */
const locked = computed<boolean>(() => props.kind === "mods" && instances.value.find((entry) => entry.id === props.instance)?.editable === false);
/** `true` while the instance is made changeable. */
const unlocking = ref(false);

/** Makes the instance changeable, so its files can be changed again. */
const unlock = async (): Promise<void> => {
  unlocking.value = true;
  try {
    await updateInstance(props.instance, {editable: true});
    notice.value = null;
  } catch {
    tell(t("pages.library.instance.content.actionError"), true);
  } finally {
    unlocking.value = false;
  }
};

/** @returns the files that match the filter */
const shown = computed<ContentFile[]>(() => filterContent(list.value?.files ?? [], filter.value));

/** @returns the files that have an update */
const updatable = computed<ContentFile[]>(() => (list.value?.files ?? []).filter((file: ContentFile) => file.update !== null));

/**
 * @param text    what to tell
 * @param error   `true` for an error
 */
const tell = (text: string, error: boolean = false): void => {
  notice.value = {text, error};
};

/**
 * @param loaded a list from the backend
 * @param round  the load it belongs to
 */
const apply = (loaded: ContentFileList, round: number): void => {
  if (round !== generation) return;
  list.value = loaded;
  for (const file of loaded.files) {
    if (file.sha1 && file.localIcon && !file.match?.iconUrl && !(file.sha1 in localIcons.value)) {
      const sha1: string = file.sha1;
      localIcons.value = {...localIcons.value, [sha1]: null};
      void contentIcon(sha1).then((icon: string | null) => localIcons.value = {...localIcons.value, [sha1]: icon});
    }
  }
};

/**
 * Loads the files and looks new ones up on the platforms in the background.
 *
 * @param recognise `true` to look new files up afterwards
 */
const load = async (recognise: boolean = true): Promise<void> => {
  const round: number = ++generation;
  try {
    apply(await listContent(props.instance, props.kind), round);
  } catch {
    if (round === generation) tell(t("pages.library.instance.content.loadError"), true);
    return;
  }
  if (recognise) {
    await recogniseFiles(false, round);
    await checkQuietly(round);
  }
};

/**
 * Checks for updates without telling anything; files checked in the last hours are skipped.
 *
 * @param round the load it belongs to
 */
const checkQuietly = async (round: number): Promise<void> => {
  if (round !== generation || !list.value?.files.some((file: ContentFile) => file.match)) return;
  checking.value = true;
  try {
    apply((await checkContentUpdates(props.instance, props.kind, false)).list, round);
  } catch {
    return;
  } finally {
    checking.value = false;
  }
};

/**
 * Looks the files up on Modrinth and CurseForge.
 *
 * @param force `true` to look every file up again
 * @param round the load it belongs to
 */
const recogniseFiles = async (force: boolean, round: number = generation): Promise<void> => {
  identifying.value = true;
  try {
    const result = await identifyContent(props.instance, props.kind, force);
    apply(result.list, round);
    if (result.offline) {
      tell(t("pages.library.instance.content.offline"), true);
    } else if (force) {
      tell(t("pages.library.instance.content.recognised", {count: result.recognised, total: result.looked}));
    }
  } catch {
    if (round === generation) tell(t("pages.library.instance.content.offline"), true);
  } finally {
    identifying.value = false;
  }
};

/** Checks the recognised files for updates. */
const checkUpdates = async (): Promise<void> => {
  checking.value = true;
  const round: number = generation;
  try {
    const result = await checkContentUpdates(props.instance, props.kind);
    apply(result.list, round);
    tell(result.found > 0 ? t("pages.library.instance.content.updatesFound", {count: result.found}) : t("pages.library.instance.content.upToDate"));
  } catch {
    tell(t("pages.library.instance.content.offline"), true);
  } finally {
    checking.value = false;
  }
};

/**
 * @param file  a file
 * @param state `true` while an action runs on it
 */
const mark = (file: string, state: boolean): void => {
  const next = new Set(busy.value);
  if (state) {
    next.add(file);
  } else {
    next.delete(file);
  }
  busy.value = next;
};

/**
 * @param error an error of a command
 * @returns the message for the user
 */
const describe = (error: unknown): string => {
  if (error instanceof IpcError && error.status === 409) return t("pages.library.instance.content.inUse");
  if (error instanceof IpcError && error.status === 403) return t("pages.library.instance.content.locked");
  return t("pages.library.instance.content.actionError");
};

/**
 * Switches a file on or off.
 *
 * @param file the file
 */
const toggle = async (file: ContentFile): Promise<void> => {
  mark(file.file, true);
  try {
    await toggleContent(props.instance, props.kind, file.file, !file.enabled);
    await load(false);
  } catch (error) {
    tell(describe(error), true);
  } finally {
    mark(file.file, false);
  }
};

/** Deletes the file that was confirmed. */
const remove = async (): Promise<void> => {
  const file: ContentFile | null = deleting.value;
  deleting.value = null;
  if (!file) return;
  mark(file.file, true);
  try {
    const failed: string[] = await deleteContent(props.instance, props.kind, [file.file]);
    if (failed.length > 0) tell(t("pages.library.instance.content.inUse"), true);
    await load(false);
  } catch (error) {
    tell(describe(error), true);
  } finally {
    mark(file.file, false);
  }
};

/**
 * Changes a file to another version.
 *
 * @param file      the file
 * @param versionId the version
 * @param project   a project on another platform, `null` for the one of the file
 * @param reload    `false` to leave reloading the list to the caller
 */
const changeVersion = async (file: ContentFile, versionId: string, project: ContentCounterpart | null = null, reload = true): Promise<void> => {
  versionsOf.value = null;
  mark(file.file, true);
  try {
    await setContentVersion(props.instance, props.kind, file.file, versionId, project);
    if (reload) await load(false);
  } catch (error) {
    tell(error instanceof IpcError && error.status === 403 ? t("pages.library.instance.content.locked")
        : error instanceof IpcError && error.status === 409 ? t("pages.library.instance.content.versionConflict") : t("pages.library.instance.content.downloadError"), true);
  } finally {
    mark(file.file, false);
  }
};

/**
 * Follows a file on a platform: at once if the platform has exactly this file, else the project is looked up there
 * and its versions are offered.
 *
 * @param file   the file
 * @param source the platform
 */
const switchSource = async (file: ContentFile, source: ContentSource): Promise<void> => {
  if (file.match?.source === source) {
    if (file.match.url) openExternal(file.match.url);
    return;
  }
  mark(file.file, true);
  try {
    if (file.sources.includes(source)) {
      apply(await setContentSource(props.instance, props.kind, file.file, source), generation);
      return;
    }
    const project: ContentCounterpart | null = await contentCounterpart(props.instance, props.kind, file.file, source);
    if (project) {
      versionsOf.value = {file, project};
    } else {
      tell(t("pages.library.instance.content.notOnSource", {source: SEARCH_SOURCES.find((s: SearchSource) => s.id === source)?.name ?? source}), true);
    }
  } catch {
    tell(t("pages.library.instance.content.offline"), true);
  } finally {
    mark(file.file, false);
  }
};

/** The platforms a file can be followed on. */
const CONTENT_SOURCES: SearchSource[] = SEARCH_SOURCES.filter((source: SearchSource) => source.id === "modrinth" || source.id === "curseforge");

/**
 * @param id a platform
 * @returns the platform as the search shows it
 */
const sourceOf = (id: ContentSource): SearchSource | undefined => CONTENT_SOURCES.find((source: SearchSource) => source.id === id);

/** The file whose platform is chosen in the popup, `null` while it is closed. */
const sourcePicker = ref<ContentFile | null>(null);

/**
 * @param file   a recognised file
 * @param source a platform
 * @returns what choosing the platform in the popup does
 */
const sourceState = (file: ContentFile, source: SearchSource): string => {
  if (file.match?.source === source.id) return t("pages.library.instance.content.sourceActive");
  if (file.sources.includes(source.id as ContentSource)) return t("pages.library.instance.content.sourceSameFile");
  return t("pages.library.instance.content.sourceProjectOnly");
};

/**
 * Follows the file on the platform chosen in the popup.
 *
 * @param source the platform
 */
const pickSource = (source: SearchSource): void => {
  const file: ContentFile | null = sourcePicker.value;
  sourcePicker.value = null;
  if (file && file.match?.source !== source.id) {
    void switchSource(file, source.id as ContentSource);
  }
};

/** Updates every file with a known update; all downloads are queued at once and the list reloads once at the end. */
const updateAll = async (): Promise<void> => {
  const files = updatable.value.filter(file => file.update && !busy.value.has(file.file));
  await Promise.all(files.map(file => changeVersion(file, file.update!.versionId, null, false)));
  await load(false);
};

/**
 * @param added what adding did
 */
const reportAdded = async (added: ContentAdded | null): Promise<void> => {
  if (!added) return;
  if (added.rejected.length > 0) {
    tell(t("pages.library.instance.content.rejected", {names: added.rejected.join(", ")}), true);
  } else if (added.added.length > 0) {
    tell(t("pages.library.instance.content.added", {count: added.added.length}));
  }
  await load(true);
};

/** Lets the user pick files to add. */
const addFiles = async (): Promise<void> => {
  adding.value = true;
  try {
    await reportAdded(await chooseContent(props.instance, props.kind));
  } catch {
    tell(t("pages.library.instance.content.actionError"), true);
  } finally {
    adding.value = false;
  }
};

/** Opens the search for this kind with the version and loader of the instance. */
const browse = (): void => {
  const tags: string[] = [];
  if (list.value?.minecraftVersion) tags.push(list.value.minecraftVersion);
  if (props.kind === "mods" && list.value?.loader && list.value.loader !== "vanilla") tags.push(list.value.loader);
  if (openSearch) {
    openSearch(SEARCH_CATEGORIES[props.kind], tags);
    return;
  }
  const query = new URLSearchParams({category: SEARCH_CATEGORIES[props.kind]});
  if (tags.length > 0) query.set("tags", tags.join(","));
  query.set("instance", props.instance);
  void router.push(openTab(`/search?${query.toString()}`).path);
};

/**
 * @param file a file
 * @returns its icon, `null` to show the icon of the kind
 */
const iconOf = (file: ContentFile): string | null => {
  if (file.match?.iconUrl) return file.match.iconUrl;
  if (file.sha1) return localIcons.value[file.sha1] ?? null;
  return null;
};

/**
 * @param file a file
 * @returns version, file name and authors, joined for the second line
 */
const details = (file: ContentFile): string => [file.version, file.file, file.authors.join(", ")].filter((value: string | null) => value).join(" · ");

/** Reloads when the window gets the focus, files may have changed outside the app. */
const onFocus = (): void => void load(false);

onMounted(() => {
  window.addEventListener("focus", onFocus);
});

/** `false` until the page was shown once; the first showing loads through the watcher. */
let shownBefore = false;

/** Reloads at once when the app changed the files of this instance, for example after an install. */
watch(contentChange, (change) => {
  if (change.instance === props.instance) void load(false);
});

/**
 * Opens the recognised project in an own tab of the app.
 *
 * @param file a file
 */
const showResource = (file: ContentFile): void => {
  const match = file.match;
  if (!match) {
    return;
  }

  const ref: SourceRef = {
    id: match.source,
    projectId: match.projectId,
    url: match.url ?? "",
  };

  rememberPreview(ref.id, ref.projectId, {
    title: match.title,
    summary: file.description ?? "",
    iconUrl: iconOf(file),
    downloads: 0,
    authors: match.authors.length > 0 ? match.authors : file.authors,
    updated: match.published ?? "",
    url: ref.url,
  });

  void router.push(showOrOpenTab(resourcePath([ref], {kind: SEARCH_CATEGORIES[props.kind] as ProjectKind, instance: props.instance})).path);
};


onActivated(() => {
  if (shownBefore) {
    void load(false);
  }
  shownBefore = true;
});

onBeforeUnmount(() => {
  window.removeEventListener("focus", onFocus);
});

watch(() => [props.instance, props.kind], () => {
  list.value = null;
  notice.value = null;
  filter.value = "";
  void load(true);
}, {immediate: true});
</script>

<template>
  <div class="content-files flex flex-col gap-2" :class="{locked}">
    <div v-if="locked" class="content-locked zyn-br-md flex items-center gap-3 p-2 px-3" role="status">
      <i class="icon-lock"></i>
      <span class="flex flex-col grow min-w-0"><strong class="text-sm">{{ t('pages.library.instance.content.lockedTitle') }}</strong><span class="text-xs opacity-70">{{ t('pages.library.instance.content.lockedText') }}</span></span>
      <button type="button" class="zyn-btn compact accent shrink-0" :disabled="unlocking" @click="unlock"><i :class="unlocking ? 'icon-refresh-cw content-spin' : 'icon-lock-open'"></i>{{ t('pages.library.instance.content.unlock') }}</button>
    </div>
    <div class="content-toolbar flex items-center gap-2">
      <input v-model="filter" type="search" class="zyn-input content-filter" :placeholder="t('pages.library.instance.content.filterCount', {count: list?.files.length ?? 0})">
      <div class="content-tools flex items-center zyn-br-md">
        <button type="button" class="zyn-btn compact transparent" :disabled="checking || !list" v-tooltip="t('pages.library.instance.content.checkUpdates')" @click="checkUpdates"><i :class="checking ? 'icon-refresh-cw content-spin' : 'icon-cloud-download'"></i></button>
        <button type="button" class="zyn-btn compact transparent" :disabled="identifying || !list" v-tooltip="t('pages.library.instance.content.recognise')" @click="recogniseFiles(true)"><i :class="identifying ? 'icon-refresh-cw content-spin' : 'icon-fingerprint'"></i></button>
        <button type="button" class="zyn-btn compact transparent" :disabled="adding || locked" v-tooltip="t('pages.library.instance.content.addFiles')" @click="addFiles"><i class="icon-file-plus"></i></button>
        <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.library.instance.content.openFolder')" @click="openContentFolder(instance, kind)"><i class="icon-folder-open"></i></button>
      </div>
      <button v-if="updatable.length > 0" type="button" class="zyn-btn compact darker" :disabled="busy.size > 0 || locked" v-tooltip="t('pages.library.instance.content.updateAll', {count: updatable.length})" @click="updateAll"><i class="icon-circle-arrow-up"></i><span class="content-label">{{ t('pages.library.instance.content.updateAllShort') }}</span><span class="content-pill">{{ updatable.length }}</span></button>
      <button type="button" class="zyn-btn compact accent" :disabled="locked" v-tooltip="t('pages.library.instance.content.browse')" @click="browse"><i class="icon-search"></i><span class="content-label">{{ t('pages.library.instance.content.browse') }}</span></button>
    </div>
    <PackBlockedFiles :instance="instance" :folder="FOLDERS[kind]" @resolved="load(true)"/>
    <p v-if="notice" class="text-xs" :class="notice.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ notice.text }}</p>
    <div v-if="!list" class="flex justify-center p-6 opacity-50"><i class="icon-refresh-cw content-spin text-xl"></i></div>
    <div v-else-if="list.files.length === 0" class="content-empty flex flex-col items-center gap-2 p-6 text-center opacity-50">
      <i class="text-3xl" :class="KIND_ICONS[kind]"></i>
      <span>{{ t('pages.library.instance.content.empty.' + kind) }}</span>
    </div>
    <div v-else class="content-list flex flex-col gap-1">
      <div v-for="file in shown" :key="file.file" class="content-row zyn-br-md" :class="{disabled: !file.enabled, busy: busy.has(file.file)}" @dblclick="showResource(file)" @click.middle="showResource(file)">
        <div class="content-icon zyn-br-md">
          <img v-if="iconOf(file)" :src="iconOf(file)!" alt="" loading="lazy" draggable="false">
          <i v-else :class="file.folder ? 'icon-folder' : KIND_ICONS[kind]"></i>
        </div>
        <div class="content-text">
          <div class="flex items-center gap-2 min-w-0">
            <strong class="content-name">{{ file.name }}</strong>
            <template v-if="file.match">
              <button type="button" class="content-badge" :style="{'--badge-color': sourceOf(file.match.source)?.color, '--badge-text': sourceOf(file.match.source)?.textColor}" :disabled="!file.match.url" v-tooltip="t('pages.library.instance.content.openSource', {source: sourceOf(file.match.source)?.name})" @click="openExternal(file.match.url!)">{{ sourceOf(file.match.source)?.name }}</button>
              <button v-if="file.sources.length > 1" type="button" class="content-switch" :disabled="busy.has(file.file) || locked" v-tooltip="t('pages.library.instance.content.chooseSource')" @click="sourcePicker = file"><i class="icon-arrow-left-right"></i></button>
            </template>
            <button v-if="file.update" type="button" class="content-update" v-tooltip="t('pages.library.instance.content.updateTo', {version: file.update.versionNumber})" :disabled="busy.has(file.file) || locked" @click="changeVersion(file, file.update.versionId)"><i class="icon-arrow-up"></i><span class="truncate">{{ file.update.versionNumber }}</span></button>
          </div>
          <span class="content-details">{{ details(file) }}</span>
        </div>
        <span class="content-size">{{ file.folder ? t('pages.library.instance.content.folder') : formatSize(file.size) }}</span>
        <i v-if="busy.has(file.file)" class="icon-refresh-cw content-spin content-busy"></i>
        <button v-else-if="file.match" type="button" class="zyn-btn compact transparent" :disabled="locked" v-tooltip="t('pages.library.instance.content.changeVersion')" @click="versionsOf = {file, project: null}"><i class="icon-history"></i></button>
        <span v-else class="content-placeholder"></span>
        <input v-if="!file.folder" type="checkbox" class="zyn-switch" :checked="file.enabled" :disabled="busy.has(file.file) || locked" v-tooltip="file.enabled ? t('pages.library.instance.content.disable') : t('pages.library.instance.content.enable')" @change="toggle(file)">
        <span v-else class="content-placeholder"></span>
        <button type="button" class="zyn-btn compact transparent hover-danger" :disabled="busy.has(file.file) || locked" v-tooltip="t('pages.library.instance.content.delete')" @click="deleting = file"><i class="icon-trash-2"></i></button>
      </div>
      <p v-if="shown.length === 0" class="text-sm opacity-50 p-2">{{ t('pages.library.instance.content.noMatch') }}</p>
    </div>
    <ModalDialog v-if="sourcePicker" icon="icon-arrow-left-right" :title="t('pages.library.instance.content.chooseSource')" width="min(26rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="sourcePicker = null">
      <div class="flex flex-col gap-2 py-2">
        <p class="text-sm opacity-70">{{ sourcePicker.name }}</p>
        <button v-for="source in CONTENT_SOURCES" :key="source.id" type="button" class="content-source zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2" :class="{active: sourcePicker.match?.source === source.id}" @click="pickSource(source)"><span class="flex items-center gap-2"><span class="content-badge" :style="{'--badge-color': source.color, '--badge-text': source.textColor}">{{ source.name }}</span><span class="text-xs opacity-60">{{ sourceState(sourcePicker, source) }}</span></span><i :class="sourcePicker.match?.source === source.id ? 'icon-check' : 'icon-chevron-right'"></i></button>
      </div>
    </ModalDialog>
    <ContentVersionDialog v-if="versionsOf" :instance="instance" :kind="kind" :file="versionsOf.file" :project="versionsOf.project" @close="versionsOf = null" @choose="(versionId: string) => changeVersion(versionsOf!.file, versionId, versionsOf!.project)"/>
    <ContentConfirmDialog v-if="deleting" :title="t('pages.library.instance.content.deleteTitle')" :message="t('pages.library.instance.content.deleteConfirm', {name: deleting.name})" :confirm="t('pages.library.instance.content.delete')" @close="deleting = null" @confirm="remove"/>
  </div>
</template>

<style scoped>
.content-files {
  container-type: inline-size;
}

.content-locked {
  background: color-mix(in srgb, var(--zyn-warning) 16%, transparent);
  border: 1px solid color-mix(in srgb, var(--zyn-warning) 40%, transparent);
}

.content-locked > .icon-lock {
  color: var(--zyn-warning);
}

.content-files.locked .content-list {
  opacity: 0.55;
  filter: grayscale(0.6);
}

.content-toolbar {
  flex-wrap: nowrap;
  min-width: 0;
}

.content-toolbar > * {
  flex-shrink: 0;
}

.content-filter {
  flex: 1 1 10rem;
  flex-shrink: 1;
  min-width: 5rem;
  max-width: 22rem;
  margin-right: auto;
}

.content-tools {
  background: var(--zyn-ov-darker-200);
}

.content-pill {
  min-width: 1.2rem;
  padding: 0 0.35rem;
  border-radius: 999px;
  background: var(--zyn-bg-accent);
  color: var(--zyn-fg-accent);
  font-size: 0.7rem;
  font-weight: 600;
  line-height: 1.2rem;
  text-align: center;
}

@container (max-width: 34rem) {
  .content-label {
    display: none;
  }
}

.content-switch {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 1.15rem;
  height: 1.15rem;
  padding: 0;
  border: none;
  border-radius: 999px;
  background: var(--zyn-ov-darker-200);
  color: inherit;
  font-size: 0.65rem;
  opacity: 0.7;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.content-switch:hover:not(:disabled) {
  opacity: 1;
  background: var(--zyn-ov-brighter-200);
}

.content-source {
  width: 100%;
  border: 1px solid transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.content-source:hover {
  border-color: var(--zyn-border);
}

.content-source.active {
  cursor: default;
}

.content-row {
  background: var(--zyn-ov-brighter-100);
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 0.75rem;
  padding: 0.5rem 0.75rem;
  transition: var(--zyn-transition);
}

.content-row:hover {
  background: var(--zyn-ov-brighter-200);
}

.content-row.disabled .content-icon,
.content-row.disabled .content-text {
  opacity: 0.45;
}

.content-icon {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 2.5rem;
  height: 2.5rem;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
  font-size: 1.1rem;
}

.content-icon img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  image-rendering: auto;
}

.content-text {
  display: flex;
  flex-direction: column;
  flex: 1 1 auto;
  min-width: 0;
}

.content-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.content-details {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 0.75rem;
  opacity: 0.5;
}

.content-badge {
  flex: 0 0 auto;
  padding: 0 0.45rem;
  border: 1px solid var(--badge-color);
  border-radius: 999px;
  background: var(--badge-color);
  color: var(--badge-text);
  font-size: 0.65rem;
  font-weight: 600;
  line-height: calc(1.15rem - 2px);
  white-space: nowrap;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.content-badge:hover:not(:disabled) {
  filter: brightness(1.1);
}

.content-update {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 0.2rem;
  height: 1.25rem;
  padding: 0 0.45rem;
  border: none;
  border-radius: 999px;
  background: var(--zyn-bg-accent);
  color: var(--zyn-fg-accent);
  max-width: 7.5rem;
  overflow: hidden;
  font-size: 0.7rem;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
}

.content-size {
  flex: 0 0 auto;
  min-width: 4.5rem;
  text-align: right;
  font-size: 0.75rem;
  opacity: 0.5;
}

.content-placeholder,
.content-busy {
  flex: 0 0 auto;
  width: 2rem;
  text-align: center;
}

.content-spin {
  display: inline-block;
  animation: content-spin 1s linear infinite;
}

@keyframes content-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
