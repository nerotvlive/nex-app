<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import LibraryInstanceIcon from "./LibraryInstanceIcon.vue";
import {useInstances, type LocalInstance} from "../../../assets/zyneon/scripts/instances";
import {instanceMenu} from "../../../assets/zyneon/scripts/instanceMenu";
import {ContextMenu} from "../../../assets/zyneon/scripts";
import {vContextMenu, type ContextMenuEntry} from "../../../assets/zyneon/scripts";

const emit = defineEmits<{
  open: [id: string];
  seeInstances: [];
}>();

const {t, d} = useI18n();
const {instances, loaded, failed} = useInstances();

/** The key that remembers grid or list. */
const LAYOUT_KEY = "nexapp.neo.library.listLayout";

/** How the instances are shown. */
const layout = ref<"grid" | "list">(readLayout());

/** The search text. */
const query = ref("");

/** How the instances are sorted. */
const sort = ref<"played" | "name" | "created">("played");

/** The sort orders in the order of the select. */
const SORTS = ["played", "name", "created"] as const;

/** @returns the remembered layout, the grid if none is remembered */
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

/** The names of the mod loaders. */
const LOADERS: Record<string, string> = {VANILLA: "Vanilla", FABRIC: "Fabric", QUILT: "Quilt", FORGE: "Forge", NEOFORGE: "NeoForge"};

/** The instances that match the search, the last played first. */
const shown = computed<LocalInstance[]>(() => {
  const text = query.value.trim().toLowerCase();
  const matching = instances.value.filter(entry => {
    if (!text) return !entry.hidden;
    return [entry.name, entry.id, entry.minecraftVersion, LOADERS[entry.loader] ?? entry.loader].some(value => value.toLowerCase().includes(text));
  });
  const sorted = [...matching];
  if (sort.value === "name") sorted.sort((a, b) => a.name.localeCompare(b.name));
  else if (sort.value === "created") sorted.sort((a, b) => b.created - a.created);
  else sorted.sort((a, b) => (b.lastPlayed ?? 0) - (a.lastPlayed ?? 0) || b.created - a.created);
  return sorted;
});

/**
 * @param entry an instance
 * @returns the Minecraft version and the mod loader as people read them
 */
const describe = (entry: LocalInstance): string => `${LOADERS[entry.loader] ?? entry.loader} ${entry.minecraftVersion}`;

/**
 * @param entry an instance
 * @returns its entries of the right-click menu
 */
const menu = (entry: LocalInstance): ContextMenuEntry[] => [{id: "instance", label: entry.name, icon: "bi bi-box", children: instanceMenu(entry, {open: () => emit("open", entry.id)})}];

/**
 * Opens the menu of an instance below its button.
 *
 * @param entry the instance
 * @param event the click on the button
 */
function openMenu(entry: LocalInstance, event: MouseEvent) {
  const anchor = (event.currentTarget as HTMLElement).getBoundingClientRect();
  ContextMenu.openAt(anchor.left, anchor.bottom + 4, instanceMenu(entry, {open: () => emit("open", entry.id)}));
}
</script>

<template>
  <div class="flex flex-col w-full h-full overflow-hidden">
    <div class="overview-menu flex items-center justify-between gap-2">
      <div class="flex items-center gap-2">
        <div class="zyn-segmented">
          <button :class="layout === 'list' ? 'active' : ''" v-tooltip="t('pages.library.overview.list')" :aria-label="t('pages.library.overview.list')" @click="setLayout('list')"><i class="bi bi-list-ul"/></button>
          <button :class="layout === 'grid' ? 'active' : ''" v-tooltip="t('pages.library.overview.grid')" :aria-label="t('pages.library.overview.grid')" @click="setLayout('grid')"><i class="bi bi-grid"/></button>
        </div>
        <select v-model="sort" class="zyn-select overview-sort" :aria-label="t('pages.library.overview.sort.title')">
          <option v-for="key in SORTS" :key="key" :value="key">{{ t("pages.library.overview.sort." + key) }}</option>
        </select>
      </div>
      <input v-model="query" type="text" class="zyn-input overview-search" :placeholder="t('pages.library.overview.search')" :aria-label="t('pages.library.overview.search')">
    </div>
    <div class="flex-1 min-h-0 overflow-hidden overflow-y-auto">
      <div v-if="failed" class="overview-note zyn-text-danger-alt">{{ t("pages.library.overview.error") }}</div>
      <div v-else-if="loaded && instances.length === 0" class="overview-note flex flex-col items-center gap-1">
        <span>{{ t("pages.library.overview.empty") }}</span>
        <span class="text-xs">{{ t("pages.library.overview.noInstances") }}</span>
      </div>
      <div v-else-if="loaded && shown.length === 0" class="overview-note">{{ t("pages.library.overview.noMatch") }}</div>
      <div v-else class="results" :class="layout">
        <article v-for="entry in shown" :key="entry.id" class="result zyn-br-md" v-context-menu="() => menu(entry)" @dblclick="emit('open', entry.id)">
          <div class="result-main">
            <div class="result-icon zyn-br-md"><LibraryInstanceIcon :instance="entry"/></div>
            <div class="result-body">
              <div class="result-title">
                <strong>{{ entry.name }}</strong>
                <span v-if="entry.owner && entry.owner !== 'Anonymous'" class="result-author">{{ t("pages.search.results.by", {author: entry.owner}) }}</span>
              </div>
              <p class="result-summary">{{ entry.summary || t("pages.library.overview.noSummary") }}</p>
              <div class="result-meta">
                <span class="result-badge">{{ describe(entry) }}</span>
                <span class="result-info"><i class="bi bi-tag"/> {{ entry.version }}</span>
                <span class="result-info"><i class="bi bi-clock-history"/> {{ entry.lastPlayed ? d(new Date(entry.lastPlayed), {dateStyle: "medium"}) : t("pages.library.overview.neverPlayed") }}</span>
              </div>
            </div>
          </div>
          <div class="result-actions">
            <button type="button" class="result-action" v-tooltip="t('pages.library.menu.instance.more')" :aria-label="t('pages.library.menu.instance.more')" @click="openMenu(entry, $event)"><i class="bi bi-three-dots"/></button>
            <button type="button" class="result-action result-open" @click="emit('open', entry.id)"><i class="bi bi-box-arrow-in-right"/>{{ t("pages.library.menu.instance.open") }}</button>
          </div>
        </article>
      </div>
    </div>
  </div>
</template>

<style scoped>
.overview-menu {
  flex-shrink: 0;
  background: var(--zyn-background-bright);
  border-bottom: 1px solid var(--zyn-border);
  padding: 0.265rem;
}

.overview-search {
  max-width: 20rem;
  min-width: 20rem;
}

.overview-sort {
  width: auto;
  flex-shrink: 0;
}

.overview-note {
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

.result:hover {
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

.result-action:hover {
  background: var(--zyn-ov-brighter-200);
}

.result-open {
  background: var(--zyn-accent);
  color: #fff;
  font-weight: 600;
}

.result-open:hover {
  background: var(--zyn-accent);
  filter: brightness(1.1);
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
}

.result-icon :deep(.instance-icon) {
  width: 100%;
  height: 100%;
  object-fit: cover;
  font-size: 2.25rem;
  display: flex;
  align-items: center;
  justify-content: center;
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
  font-size: 0.85rem;
  opacity: 0.85;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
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
  background: var(--zyn-ov-darker-200);
}
</style>
