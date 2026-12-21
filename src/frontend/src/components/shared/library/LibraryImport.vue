<script setup lang="ts">
import {computed, onMounted, reactive, ref} from "vue";
import {useI18n} from "vue-i18n";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {ContextMenu, type ContextMenuEntry} from "../../../assets/zyneon/scripts";
import type {ModLoader} from "../../../assets/zyneon/scripts/instances";
import {addImportFolder, importLauncherInstance, importPackFile, listLaunchers, removeImportFolder, type ForeignInstance, type ForeignLauncher, type ImportMode} from "../../../assets/zyneon/scripts/packs";

const emit = defineEmits<{
  open: [id: string];
  newInstance: [];
}>();

const {t, d} = useI18n();

/** The names of the mod loaders. */
const LOADERS: Record<ModLoader, string> = {VANILLA: "Vanilla", FABRIC: "Fabric", QUILT: "Quilt", FORGE: "Forge", NEOFORGE: "NeoForge"};

/** The colors and icons of the launchers, like the colors of the search sources. */
const LAUNCHERS: Record<string, { color: string; text: string; icon: string }> = {
  curseforge: {color: "#f16436", text: "#ffffff", icon: "bi-fire"},
  modrinth: {color: "#1bd96a", text: "#0b2b17", icon: "bi-box-seam"},
  prism: {color: "#9d7ad8", text: "#ffffff", icon: "bi-gem"},
  multimc: {color: "#6a9c3a", text: "#ffffff", icon: "bi-grid-3x3"},
  technic: {color: "#e2382e", text: "#ffffff", icon: "bi-gear-wide-connected"},
  minecraft: {color: "#3c8527", text: "#ffffff", icon: "bi-box"},
  custom: {color: "var(--zyn-accent)", text: "#ffffff", icon: "bi-folder"}
};

/** The key that remembers grid or list. */
const LAYOUT_KEY = "nexapp.neo.library.listLayout";

/** How the instances are shown. */
const layout = ref<"grid" | "list">(readLayout());

/** The other launchers, `null` while they are looked up. */
const launchers = ref<ForeignLauncher[] | null>(null);

/** The search text. */
const query = ref("");

/** The launcher to show, empty for all. */
const launcherFilter = ref("");

/** `true` to hide instances that were already imported. */
const hideImported = ref(false);

/** The game directories that are being imported. */
const busy = reactive(new Set<string>());

/** The game directories the user selected. */
const selected = reactive(new Set<string>());

/** The message under the bar, `null` without one. */
const notice = ref<{ text: string; error: boolean; open?: string } | null>(null);

/** The instances that wait for the confirmation of a move. */
const confirmMove = ref<ForeignInstance[] | null>(null);

/** `true` while a pack file is imported. */
const importingFile = ref(false);

/** @returns the remembered layout, the list if none is remembered */
function readLayout(): "grid" | "list" {
  try {
    return localStorage.getItem(LAYOUT_KEY) === "grid" ? "grid" : "list";
  } catch {
    return "list";
  }
}

/**
 * Shows the instances as a grid or a list and remembers it.
 *
 * @param value the layout
 */
function setLayout(value: "grid" | "list") {
  layout.value = value;
  try {
    localStorage.setItem(LAYOUT_KEY, value);
  } catch {
    return;
  }
}

/** Looks up the other launchers. */
async function load() {
  launchers.value = null;
  try {
    launchers.value = await listLaunchers();
  } catch {
    launchers.value = [];
  }
}

onMounted(() => void load());

/** Every instance with the launcher it belongs to. */
const all = computed<{ launcher: ForeignLauncher; instance: ForeignInstance }[]>(() =>
    (launchers.value ?? []).flatMap(launcher => launcher.instances.map(instance => ({launcher, instance}))));

/** The instances that match the search and filters, the last played first. */
const shown = computed(() => {
  const text = query.value.trim().toLowerCase();
  return all.value.filter(({launcher, instance}) => {
    if (launcherFilter.value && launcher.folder !== launcherFilter.value) return false;
    if (hideImported.value && instance.imported) return false;
    if (!text) return true;
    return [instance.name, launcher.name, instance.minecraft ?? "", LOADERS[instance.loader], instance.pack?.title ?? ""].some(value => value.toLowerCase().includes(text));
  }).sort((a, b) => (b.instance.lastPlayed ?? 0) - (a.instance.lastPlayed ?? 0));
});

/** The selected instances that can still be imported. */
const selection = computed(() => shown.value.map(entry => entry.instance).filter(instance => selected.has(instance.folder) && canImport(instance)));

/**
 * @param instance an instance of another launcher
 * @returns `true` if it can be imported now
 */
const canImport = (instance: ForeignInstance): boolean => !instance.imported && instance.minecraft !== null && !busy.has(instance.folder);

/**
 * @param id a launcher id
 * @returns its color and icon
 */
const style = (id: string) => LAUNCHERS[id] ?? LAUNCHERS.custom!;

/**
 * @param instance an instance of another launcher
 * @returns its mod loader and Minecraft version as people read them
 */
const describe = (instance: ForeignInstance): string => `${LOADERS[instance.loader]} ${instance.minecraft ?? t("pages.library.home.unknownVersion")}`;

/**
 * @param instances the instances to import
 * @returns the import modes as menu entries; moving is only offered if every instance can be moved
 */
const modeMenu = (instances: ForeignInstance[]): ContextMenuEntry[] => [
  {id: "copy", labelKey: "pages.library.home.modes.copy", icon: "bi bi-files", action: () => void start(instances, "copy")},
  {id: "move", labelKey: "pages.library.home.modes.move", icon: "bi bi-box-arrow-right", disabled: !instances.every(instance => instance.movable), action: () => void start(instances, "move")},
  {id: "link", labelKey: "pages.library.home.modes.link", icon: "bi bi-link-45deg", action: () => void start(instances, "link")}
];

/**
 * Opens the menu with the import modes below a button.
 *
 * @param instances the instances to import
 * @param event     the click on the button
 */
function openModes(instances: ForeignInstance[], event: MouseEvent) {
  const anchor = (event.currentTarget as HTMLElement).getBoundingClientRect();
  ContextMenu.openAt(anchor.left, anchor.bottom + 4, modeMenu(instances));
}

/**
 * Imports instances; a move is confirmed first.
 *
 * @param instances the instances
 * @param mode      how they are taken over
 */
async function start(instances: ForeignInstance[], mode: ImportMode) {
  if (mode === "move" && confirmMove.value === null) {
    confirmMove.value = instances;
    return;
  }
  confirmMove.value = null;
  notice.value = null;
  let last: string | null = null;
  let failed = 0;
  for (const instance of instances) {
    if (!canImport(instance)) continue;
    busy.add(instance.folder);
    try {
      last = await importLauncherInstance(instance.folder, mode);
      selected.delete(instance.folder);
    } catch (reason) {
      failed++;
      notice.value = {text: t("pages.library.home.importFailedName", {name: instance.name}) + (reason instanceof IpcError ? ` ${reason.message}` : ""), error: true};
    } finally {
      busy.delete(instance.folder);
    }
  }
  await load();
  if (last && failed === 0) {
    notice.value = {text: t("pages.library.home.imported", instances.length), error: false, open: last};
  }
}

/** Lets the user add a folder to search. */
async function addFolder() {
  try {
    const result = await addImportFolder();
    if (result) launchers.value = result;
  } catch (reason) {
    notice.value = {text: t(reason instanceof IpcError && reason.status === 422 ? "pages.library.home.folderEmpty" : "pages.library.home.folderFailed"), error: true};
  }
}

/**
 * Stops searching a folder the user added.
 *
 * @param launcher the folder
 */
async function removeFolder(launcher: ForeignLauncher) {
  launchers.value = await removeImportFolder(launcher.folder).catch(() => launchers.value);
  if (launcherFilter.value === launcher.folder) launcherFilter.value = "";
}

/** Imports a modpack file the user chooses. */
async function importFile() {
  if (importingFile.value) return;
  importingFile.value = true;
  notice.value = null;
  try {
    const result = await importPackFile();
    if (result) emit("open", result.instanceId);
  } catch (reason) {
    notice.value = {text: t("pages.library.home.importFailed") + (reason instanceof IpcError ? ` ${reason.message}` : ""), error: true};
  } finally {
    importingFile.value = false;
  }
}

/**
 * @param instance an instance of another launcher
 * @param checked  `true` to select it
 */
function toggle(instance: ForeignInstance, checked: boolean) {
  if (checked) selected.add(instance.folder);
  else selected.delete(instance.folder);
}

/** The launchers of the instances waiting for a move, as text. */
const moveFrom = computed(() => [...new Set((confirmMove.value ?? []).map(instance => (launchers.value ?? []).find(launcher => launcher.instances.includes(instance))?.name ?? ""))].join(", "));
</script>

<template>
  <div class="home flex flex-col w-full h-full overflow-hidden">
    <div class="home-menu flex items-center gap-2 justify-between">
      <div class="flex items-center gap-2">
        <div class="zyn-segmented">
          <button :class="layout === 'list' ? 'active' : ''" v-tooltip="t('pages.library.overview.list')" :aria-label="t('pages.library.overview.list')" @click="setLayout('list')"><i class="bi bi-list-ul"/></button>
          <button :class="layout === 'grid' ? 'active' : ''" v-tooltip="t('pages.library.overview.grid')" :aria-label="t('pages.library.overview.grid')" @click="setLayout('grid')"><i class="bi bi-grid"/></button>
        </div>
        <select v-model="launcherFilter" class="zyn-select home-select" :aria-label="t('pages.library.home.launcher')">
          <option value="">{{ t("pages.library.home.allLaunchers") }}</option>
          <option v-for="launcher in launchers ?? []" :key="launcher.folder" :value="launcher.folder">{{ launcher.name }} ({{ launcher.instances.length }})</option>
        </select>
      </div>
      <div class="flex items-center gap-2 w-full justify-end">
        <button type="button" class="zyn-btn compact transparent shrink-0" :class="{'active-darker': hideImported}" v-tooltip="t('pages.library.home.hideImported')" :aria-label="t('pages.library.home.hideImported')" :aria-pressed="hideImported" @click="hideImported = !hideImported"><i class="bi" :class="hideImported ? 'bi-eye-slash' : 'bi-eye'"/></button>
        <button type="button" class="zyn-btn compact transparent shrink-0" v-tooltip="t('pages.library.home.addFolder')" :aria-label="t('pages.library.home.addFolder')" @click="addFolder"><i class="bi bi-folder-plus"/></button>
        <button type="button" class="zyn-btn compact transparent shrink-0" v-tooltip="t('pages.library.home.rescan')" :aria-label="t('pages.library.home.rescan')" @click="load"><i class="bi bi-arrow-clockwise"/></button>
        <button type="button" class="zyn-btn compact transparent shrink-0" :disabled="importingFile" v-tooltip="t('pages.library.home.importFileHint')" @click="importFile"><i class="bi" :class="importingFile ? 'bi-arrow-repeat home-spin' : 'bi-file-earmark-arrow-down'"/></button>
        <input v-model="query" type="text" class="zyn-input home-search" :placeholder="t('pages.library.home.search')" :aria-label="t('pages.library.home.search')">
      </div>
    </div>
    <div v-if="selection.length > 0" class="home-selection flex items-center gap-2">
      <i class="bi bi-check2-square"/>
      <span class="grow">{{ t("pages.library.home.selected", selection.length) }}</span>
      <button type="button" class="zyn-btn compact transparent" @click="selected.clear()">{{ t("pages.library.home.clearSelection") }}</button>
      <div class="home-split">
        <button type="button" class="result-action result-import" @click="start(selection, 'copy')"><i class="bi bi-box-arrow-in-down"/>{{ t("pages.library.home.importSelected") }}</button>
        <button type="button" class="result-action result-import result-caret" :aria-label="t('pages.library.home.modes.title')" @click="openModes(selection, $event)"><i class="bi bi-chevron-down"/></button>
      </div>
    </div>
    <p v-if="notice" class="home-notice text-xs" :class="notice.error ? 'zyn-text-danger-alt' : ''" role="status">
      {{ notice.text }}
      <button v-if="notice.open" type="button" class="zyn-btn compact transparent home-open" @click="emit('open', notice.open)">{{ t("pages.library.home.openImported") }} <i class="bi bi-arrow-right"/></button>
    </p>
    <div class="flex-1 min-h-0 overflow-hidden overflow-y-auto">
      <div v-if="launchers === null" class="home-note"><i class="bi bi-arrow-repeat home-spin"/> {{ t("pages.library.home.searching") }}</div>
      <div v-else-if="launchers.length === 0" class="home-note flex flex-col items-center gap-2">
        <i class="bi bi-box-arrow-in-down text-3xl"/>
        <span>{{ t("pages.library.home.noLaunchers") }}</span>
        <button type="button" class="zyn-btn compact darker" @click="addFolder"><i class="bi bi-folder-plus"/><span>{{ t("pages.library.home.addFolder") }}</span></button>
      </div>
      <div v-else-if="shown.length === 0" class="home-note">{{ t("pages.library.home.noMatch") }}</div>
      <div v-else class="results" :class="layout">
        <article v-for="{launcher, instance} in shown" :key="instance.folder" class="result zyn-br-md" :class="{selected: selected.has(instance.folder)}">
          <div class="result-main">
            <div class="result-icon zyn-br-md">
              <img v-if="instance.icon" :src="instance.icon" alt="" loading="lazy">
              <i v-else class="bi" :class="style(launcher.id).icon"/>
            </div>
            <div class="result-body">
              <div class="result-title">
                <strong>{{ instance.name }}</strong>
                <span class="result-author">{{ t("pages.library.home.inLauncher", {launcher: launcher.name}) }}</span>
              </div>
              <p class="result-summary" v-tooltip="instance.folder">{{ instance.folder }}</p>
              <div class="result-meta">
                <span class="result-badge" :style="{background: style(launcher.id).color, color: style(launcher.id).text}">{{ launcher.name }}</span>
                <span class="result-badge neutral">{{ describe(instance) }}</span>
                <span v-if="instance.pack" class="result-info"><i class="bi bi-box-seam"/> {{ instance.pack.title ?? t("pages.library.home.pack") }}</span>
                <span v-if="instance.mods > 0" class="result-info"><i class="bi bi-puzzle"/> {{ t("pages.library.home.mods", instance.mods) }}</span>
                <span v-if="instance.lastPlayed" class="result-info"><i class="bi bi-clock-history"/> {{ d(new Date(instance.lastPlayed), {dateStyle: "medium"}) }}</span>
              </div>
            </div>
          </div>
          <div class="result-actions">
            <button v-if="launcher.added" type="button" class="result-action" v-tooltip="t('pages.library.home.removeFolder')" :aria-label="t('pages.library.home.removeFolder')" @click="removeFolder(launcher)"><i class="bi bi-folder-minus"/></button>
            <button v-if="canImport(instance)" type="button" class="result-action result-check" :class="{checked: selected.has(instance.folder)}" v-tooltip="t('pages.library.home.select')" :aria-label="t('pages.library.home.select')" :aria-pressed="selected.has(instance.folder)" @click="toggle(instance, !selected.has(instance.folder))"><i class="bi" :class="selected.has(instance.folder) ? 'bi-check-square-fill' : 'bi-square'"/></button>
            <button v-if="instance.imported" type="button" class="result-action" @click="emit('open', instance.imported)"><i class="bi bi-check2"/>{{ t("pages.library.home.importedOpen") }}</button>
            <div v-else class="home-split" v-tooltip="instance.minecraft === null ? t('pages.library.home.unknownHint') : ''">
              <button type="button" class="result-action result-import" :disabled="!canImport(instance)" @click="start([instance], 'copy')"><i class="bi" :class="busy.has(instance.folder) ? 'bi-arrow-repeat home-spin' : 'bi-box-arrow-in-down'"/>{{ busy.has(instance.folder) ? t("pages.library.home.importing") : t("pages.library.home.import") }}</button>
              <button type="button" class="result-action result-import result-caret" :disabled="!canImport(instance)" :aria-label="t('pages.library.home.modes.title')" @click="openModes([instance], $event)"><i class="bi bi-chevron-down"/></button>
            </div>
          </div>
        </article>
      </div>
    </div>

    <ModalDialog v-if="confirmMove" icon="bi bi-box-arrow-right" :title="t('pages.library.home.moveTitle')" width="min(28rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="confirmMove = null">
      <div class="flex flex-col gap-3 py-2">
        <p class="text-sm">{{ t("pages.library.home.moveMessage", {count: confirmMove.length, launcher: moveFrom}, confirmMove.length) }}</p>
        <p class="text-xs opacity-70">{{ t("pages.library.home.moveHint") }}</p>
        <div class="flex justify-end gap-2">
          <button type="button" class="zyn-btn compact transparent" @click="confirmMove = null">{{ t("pages.library.home.cancel") }}</button>
          <button type="button" class="zyn-btn compact accent" @click="start(confirmMove, 'move')"><i class="bi bi-box-arrow-right"/><span>{{ t("pages.library.home.move") }}</span></button>
        </div>
      </div>
    </ModalDialog>
  </div>
</template>

<style scoped>
.home {
  container-type: inline-size;
}

.home-menu,
.home-selection {
  flex-shrink: 0;
  background: var(--zyn-background-bright);
  border-bottom: 1px solid var(--zyn-border);
  padding: 0.225rem;
}

.home-selection {
  padding: 0.275rem 0.75rem;
  font-size: 0.85rem;
}

.home-search {
  flex: 1;
  max-width: 20rem;
}

.home-select {
  width: auto;
  max-width: 12rem;
  flex-shrink: 1;
  min-width: 0;
}

@container (max-width: 46rem) {
  .home-label {
    display: none;
  }
}

.home-notice {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.4rem 0.75rem;
  border-bottom: 1px solid var(--zyn-border);
}

.home-open {
  margin-left: auto;
}

.home-note {
  padding: 1rem;
  text-align: center;
  opacity: 0.65;
  font-size: 0.85rem;
}

.results {
  display: grid;
  gap: 0.5rem;
  padding: 0.5rem;
}

.results.grid {
  grid-template-columns: repeat(auto-fill, minmax(17rem, 1fr));
}

.result {
  display: flex;
  gap: 0.75rem;
  align-items: center;
  padding: 0.75rem;
  background: var(--zyn-ov-brighter-100);
  transition: var(--zyn-transition);
}

.result:hover,
.result.selected {
  background: var(--zyn-ov-brighter-200);
}

.result-main {
  display: flex;
  gap: 0.75rem;
  flex: 1;
  min-width: 0;
  align-self: stretch;
}

.result-actions {
  flex: 0 0 auto;
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  align-items: center;
  gap: 0.25rem;
}

.result-action {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  height: 1.5rem;
  padding: 0 0.5rem;
  border: none;
  border-radius: var(--zyn-br-md, 0.75rem);
  background: var(--zyn-ov-darker-200);
  color: inherit;
  font-size: 0.75rem;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.result-action:hover:not(:disabled) {
  background: var(--zyn-ov-brighter-200);
}

.result-check.checked {
  color: var(--zyn-accent-alt);
}

.home-split {
  display: inline-flex;
  gap: 1px;
}

.result-import {
  background: var(--zyn-accent);
  color: #ffffff;
  font-weight: 600;
}

.result-import:hover:not(:disabled) {
  background: var(--zyn-accent);
  filter: brightness(1.1);
}

.result-import:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.home-split .result-import:first-child {
  border-top-right-radius: 0;
  border-bottom-right-radius: 0;
}

.result-caret {
  border-top-left-radius: 0;
  border-bottom-left-radius: 0;
  padding: 0 0.4rem;
}

.results.grid .result {
  flex-direction: column;
  align-items: stretch;
}

.results.grid .result-actions {
  justify-content: flex-start;
}

.result-icon {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 4rem;
  height: 4rem;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
  font-size: 1.75rem;
}

.result-icon img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.result-body {
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
  min-width: 0;
  flex: 1;
}

.result-title {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0.5rem;
}

.result-author {
  font-size: 0.8rem;
  opacity: 0.65;
}

.result-summary {
  margin: 0;
  font-size: 0.75rem;
  opacity: 0.6;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: var(--zyn-font-mono, monospace);
}

.result-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  margin-top: auto;
  font-size: 0.8rem;
}

.result-info {
  opacity: 0.75;
}

.result-badge {
  padding: 0 0.5rem;
  border-radius: 999px;
  font-size: 0.7rem;
  font-weight: 600;
  line-height: 1.25rem;
}

.result-badge.neutral {
  background: var(--zyn-ov-darker-200);
}

.home-spin {
  display: inline-block;
  animation: home-spin 1s linear infinite;
}

@keyframes home-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
