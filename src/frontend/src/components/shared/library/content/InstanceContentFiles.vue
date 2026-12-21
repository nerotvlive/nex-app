<script setup lang="ts">
import {computed, onActivated, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {useRouter} from "vue-router";
import {IpcError} from "../../../../assets/zyneon/scripts/api";
import {openExternal} from "../../../../assets/zyneon/scripts/shared";
import {openTab} from "../../../../assets/zyneon/scripts/tabs";
import {SEARCH_SOURCES, type SearchSource} from "../../../../assets/zyneon/scripts/search";
import {checkContentUpdates, chooseContent, contentCounterpart, contentIcon, deleteContent, dropContent, filterContent, formatSize, identifyContent, listContent, onFileDrop, openContentFolder, setContentSource, setContentVersion, toggleContent, type ContentAdded, type ContentCounterpart, type ContentFile, type ContentFileKind, type ContentFileList, type ContentSource} from "../../../../assets/zyneon/scripts/content";
import ContentVersionDialog from "./ContentVersionDialog.vue";
import ContentConfirmDialog from "./ContentConfirmDialog.vue";
import PackBlockedFiles from "../../install/PackBlockedFiles.vue";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
  /** The kind of content that is listed. */
  kind: ContentFileKind;
}>();

const {t} = useI18n();
const router = useRouter();

/** The icon of the kind, for files without an icon. */
const KIND_ICONS: Record<ContentFileKind, string> = {mods: "bi-code-slash", resourcepacks: "bi-brush", shaders: "bi-cloud-fog2"};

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
 */
const changeVersion = async (file: ContentFile, versionId: string, project: ContentCounterpart | null = null): Promise<void> => {
  versionsOf.value = null;
  mark(file.file, true);
  try {
    await setContentVersion(props.instance, props.kind, file.file, versionId, project);
    await load(false);
  } catch (error) {
    tell(error instanceof IpcError && error.status === 409 ? t("pages.library.instance.content.versionConflict") : t("pages.library.instance.content.downloadError"), true);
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

/**
 * @param file   a recognised file
 * @param source a platform
 * @returns the tooltip of its badge
 */
const badgeTooltip = (file: ContentFile, source: SearchSource): string => {
  if (file.match?.source === source.id) return t("pages.library.instance.content.openSource", {source: source.name});
  if (file.sources.includes(source.id as ContentSource)) return t("pages.library.instance.content.switchSource", {source: source.name});
  return t("pages.library.instance.content.findOnSource", {source: source.name});
};

/** Updates every file with a known update, one after the other. */
const updateAll = async (): Promise<void> => {
  for (const file of [...updatable.value]) {
    if (file.update) await changeVersion(file, file.update.versionId);
  }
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

/** Stops listening to dropped files. */
let stopDrop: (() => void) | null = null;

/** Reloads when the window gets the focus, files may have changed outside the app. */
const onFocus = (): void => void load(false);

onMounted(() => {
  stopDrop = onFileDrop((token: string) => {
    adding.value = true;
    void dropContent(props.instance, props.kind, token).then(reportAdded).catch(() => tell(t("pages.library.instance.content.actionError"), true)).finally(() => adding.value = false);
  });
  window.addEventListener("focus", onFocus);
});

/** `false` until the page was shown once; the first showing loads through the watcher. */
let shownBefore = false;

onActivated(() => {
  if (shownBefore) {
    void load(false);
  }
  shownBefore = true;
});

onBeforeUnmount(() => {
  stopDrop?.();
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
  <div class="content-files flex flex-col gap-2">
    <div class="content-toolbar flex items-center gap-2">
      <input v-model="filter" type="search" class="zyn-input content-filter" :placeholder="t('pages.library.instance.content.filter')">
      <span class="content-count text-xs opacity-50">{{ t('pages.library.instance.content.count', {count: list?.files.length ?? 0}) }}</span>
      <button v-if="updatable.length > 0" type="button" class="zyn-btn compact darker" :disabled="busy.size > 0" v-tooltip="t('pages.library.instance.content.updateAll', {count: updatable.length})" @click="updateAll"><i class="bi bi-arrow-up-circle"></i><span class="content-label">{{ t('pages.library.instance.content.updateAll', {count: updatable.length}) }}</span></button>
      <button type="button" class="zyn-btn compact darker" :disabled="checking || !list" v-tooltip="t('pages.library.instance.content.checkUpdates')" @click="checkUpdates"><i class="bi" :class="checking ? 'bi-arrow-repeat content-spin' : 'bi-cloud-arrow-down'"></i><span class="content-label">{{ t('pages.library.instance.content.checkUpdates') }}</span></button>
      <button type="button" class="zyn-btn compact darker" :disabled="identifying || !list" v-tooltip="t('pages.library.instance.content.recognise')" @click="recogniseFiles(true)"><i class="bi" :class="identifying ? 'bi-arrow-repeat content-spin' : 'bi-fingerprint'"></i><span class="content-label">{{ t('pages.library.instance.content.recognise') }}</span></button>
      <button type="button" class="zyn-btn compact darker" :disabled="adding" v-tooltip="t('pages.library.instance.content.addFiles')" @click="addFiles"><i class="bi bi-file-earmark-plus"></i><span class="content-label">{{ t('pages.library.instance.content.addFiles') }}</span></button>
      <button type="button" class="zyn-btn compact darker" v-tooltip="t('pages.library.instance.content.openFolder')" @click="openContentFolder(instance, kind)"><i class="bi bi-folder2-open"></i></button>
      <button type="button" class="zyn-btn compact accent" @click="browse"><i class="bi bi-search"></i><span class="content-label">{{ t('pages.library.instance.content.browse') }}</span></button>
    </div>
    <PackBlockedFiles :instance="instance" :folder="FOLDERS[kind]" @resolved="load(true)"/>
    <p v-if="notice" class="text-xs" :class="notice.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ notice.text }}</p>
    <div v-if="!list" class="flex justify-center p-6 opacity-50"><i class="bi bi-arrow-repeat content-spin text-xl"></i></div>
    <div v-else-if="list.files.length === 0" class="content-empty flex flex-col items-center gap-2 p-6 text-center opacity-50">
      <i class="bi text-3xl" :class="KIND_ICONS[kind]"></i>
      <span>{{ t('pages.library.instance.content.empty.' + kind) }}</span>
      <span class="text-xs">{{ t('pages.library.instance.content.dropHint') }}</span>
    </div>
    <div v-else class="flex flex-col gap-1">
      <div v-for="file in shown" :key="file.file" class="content-row zyn-ov-darker-200 zyn-br-md" :class="{disabled: !file.enabled, busy: busy.has(file.file)}">
        <div class="content-icon zyn-br-md">
          <img v-if="iconOf(file)" :src="iconOf(file)!" alt="" loading="lazy" draggable="false">
          <i v-else class="bi" :class="file.folder ? 'bi-folder2' : KIND_ICONS[kind]"></i>
        </div>
        <div class="content-text">
          <div class="flex items-center gap-2 min-w-0">
            <strong class="content-name">{{ file.name }}</strong>
            <template v-if="file.match">
              <button v-for="source in SEARCH_SOURCES" :key="source.id" type="button" class="content-badge" :class="{active: file.match.source === source.id, missing: !file.sources.includes(source.id as ContentSource)}" :style="{'--badge-color': source.color, '--badge-text': source.textColor}" :disabled="busy.has(file.file)" v-tooltip="badgeTooltip(file, source)" @click="switchSource(file, source.id as ContentSource)">{{ source.name }}</button>
            </template>
            <button v-if="file.update" type="button" class="content-update" v-tooltip="t('pages.library.instance.content.updateTo', {version: file.update.versionNumber})" :disabled="busy.has(file.file)" @click="changeVersion(file, file.update.versionId)"><i class="bi bi-arrow-up"></i>{{ file.update.versionNumber }}</button>
          </div>
          <span class="content-details">{{ details(file) }}</span>
        </div>
        <span class="content-size">{{ file.folder ? t('pages.library.instance.content.folder') : formatSize(file.size) }}</span>
        <i v-if="busy.has(file.file)" class="bi bi-arrow-repeat content-spin content-busy"></i>
        <button v-else-if="file.match" type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.library.instance.content.changeVersion')" @click="versionsOf = {file, project: null}"><i class="bi bi-clock-history"></i></button>
        <span v-else class="content-placeholder"></span>
        <input v-if="!file.folder" type="checkbox" class="zyn-switch" :checked="file.enabled" :disabled="busy.has(file.file)" v-tooltip="file.enabled ? t('pages.library.instance.content.disable') : t('pages.library.instance.content.enable')" @change="toggle(file)">
        <span v-else class="content-placeholder"></span>
        <button type="button" class="zyn-btn compact transparent hover-danger" :disabled="busy.has(file.file)" v-tooltip="t('pages.library.instance.content.delete')" @click="deleting = file"><i class="bi bi-trash3"></i></button>
      </div>
      <p v-if="shown.length === 0" class="text-sm opacity-50 p-2">{{ t('pages.library.instance.content.noMatch') }}</p>
    </div>
    <ContentVersionDialog v-if="versionsOf" :instance="instance" :kind="kind" :file="versionsOf.file" :project="versionsOf.project" @close="versionsOf = null" @choose="(versionId: string) => changeVersion(versionsOf!.file, versionId, versionsOf!.project)"/>
    <ContentConfirmDialog v-if="deleting" :title="t('pages.library.instance.content.deleteTitle')" :message="t('pages.library.instance.content.deleteConfirm', {name: deleting.name})" :confirm="t('pages.library.instance.content.delete')" @close="deleting = null" @confirm="remove"/>
  </div>
</template>

<style scoped>
.content-files {
  container-type: inline-size;
}

.content-toolbar {
  flex-wrap: nowrap;
}

.content-filter {
  flex: 1 1 8rem;
  min-width: 6rem;
  max-width: 18rem;
}

.content-count {
  flex: 1 1 auto;
  white-space: nowrap;
}

@container (max-width: 56rem) {
  .content-label {
    display: none;
  }

  .content-count {
    visibility: hidden;
  }
}

.content-row {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 0.75rem;
  padding: 0.5rem 0.75rem;
  transition: var(--zyn-transition);
}

.content-row:hover {
  background: var(--zyn-ov-darker-300, var(--zyn-ov-darker-200));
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
  background: transparent;
  color: var(--badge-color);
  font-size: 0.65rem;
  font-weight: 600;
  line-height: calc(1.15rem - 2px);
  white-space: nowrap;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.content-badge:hover:not(:disabled) {
  background: color-mix(in srgb, var(--badge-color) 20%, transparent);
}

.content-badge.active {
  background: var(--badge-color);
  color: var(--badge-text);
}

.content-badge.missing {
  border-style: dashed;
  opacity: 0.45;
}

.content-badge.missing:hover:not(:disabled) {
  opacity: 0.9;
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
