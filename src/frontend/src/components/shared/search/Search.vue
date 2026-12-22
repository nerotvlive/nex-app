<script setup lang="ts">
import {useI18n} from "vue-i18n";
import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watch } from "vue";
import {useRoute, useRouter} from "vue-router";
import {takeQuery} from "../../../assets/zyneon/scripts/query";
import DesktopSideMenu from "../DesktopSideMenu.vue";
import {useTabTitle} from "../../../assets/zyneon/scripts/tabs";
import Card from "../desktopelements/Card.vue";
import SearchFilterCard from "./SearchFilterCard.vue";
import SearchResult from "./SearchResult.vue";
import {contentKindOf, installedProjects, type ContentFileKind} from "../../../assets/zyneon/scripts/content";
import {useInstances, type LocalInstance} from "../../../assets/zyneon/scripts/instances";
import {
  parseSearchParams,
  type SearchParams,
  parseTargetInstance,
  PROJECT_KINDS,
  SEARCH_SOURCES,
  SORT_KEYS,
  type FilterGroup,
  type FilterOption,
  type SearchSource,
  useSearch,
  parseViewType,
  storedViewType,
  VIEW_KEY,
  type ViewType,
} from "../../../assets/zyneon/scripts/search";
const { t, te } = useI18n();

const props = withDefaults(defineProps<{
  transition?: boolean
  opened?: boolean
  fix?: boolean
  /** Library mode: no search field while closed (opened with `open`), no kind selector, removing the target instance closes it. */
  hideBar?: boolean
}>(), {
  transition: false,
  opened: false,
  fix: false,
  hideBar: false,
});

/** List or grid, a link can choose it with `viewType`. */
const viewType = ref<ViewType>(parseViewType(new URLSearchParams(location.search).get("viewType")) ?? storedViewType());

const setViewType = (type_: ViewType) => {
  viewType.value = type_;
  localStorage.setItem(VIEW_KEY, type_);
};


const {
  kind, query, sort, enabled, groups, selection, hits, loading, loadingFilters, hasMore, errors, activeSources,
  activate, applyPreset, setEnabled, toggleOption, clearSelection, searchNow, loadMore,
} = useSearch();

/** The instance the search installs into, `null` to ask on every install. */
const target = ref<string | null>(props.hideBar ? null : parseTargetInstance(location.search));

/** The link parameters the search handles; they are removed from the address once applied. */
const LINK_PARAMS = ["category", "query", "order", "tags", "viewType", "instance"];

const route = useRoute();
const router = useRouter();

/** The path the search is shown at, link parameters elsewhere belong to other pages. */
const searchPath = route.path;

/** `false` while the page is kept in the background. */
let shown = true;

/**
 * Applies link parameters that arrive while the search is already shown, then removes them from the address. The
 * parameters of the first visit were read when the search was created, they are only removed.
 *
 * @param initial `true` for the first visit
 */
const takeLinkParams = (initial: boolean): void => {
  if (!shown || props.hideBar || route.path !== searchPath) return;
  const taken = takeQuery(router, route, LINK_PARAMS);
  if (initial || Object.keys(taken).length === 0) return;
  applyPreset(parseSearchParams(new URLSearchParams(taken).toString()));
  target.value = taken.instance ?? null;
  const view = parseViewType(taken.viewType ?? null);
  if (view) setViewType(view);
};

onMounted(() => takeLinkParams(true));
/** Counts the activations; the first one belongs to the first visit, which `onMounted` handles. */
let activations = 0;
onActivated(() => {
  shown = true;
  if (activations++ > 0) takeLinkParams(false);
});
onDeactivated(() => {
  shown = false;
});
watch(() => route.query, () => takeLinkParams(false));

const {instances} = useInstances();

/** @returns the instance the search installs into, `undefined` if there is none or it is gone */
const targetInstance = computed<LocalInstance | undefined>(() => instances.value.find((instance: LocalInstance) => instance.id === target.value));

/** The projects in the target instance, as `source:projectId` keys. */
const installed = ref<Set<string>>(new Set());

/** Counts the loads of the installed projects, so a late answer for another kind is dropped. */
let installedLoad = 0;

/** Loads which projects of the shown kind are in the target instance. */
const loadInstalled = async (): Promise<void> => {
  const load: number = ++installedLoad;
  const folder: ContentFileKind | null = contentKindOf(kind.value);
  if (!target.value || !folder) {
    installed.value = new Set();
    return;
  }
  try {
    const keys: Set<string> = await installedProjects(target.value, folder);
    if (load === installedLoad) {
      installed.value = keys;
    }
  } catch {
    if (load === installedLoad) {
      installed.value = new Set();
    }
  }
};

/** Stops installing into the target instance; without the bar the search only installs into it, so it closes. */
const clearTarget = (): void => {
  target.value = null;
  if (props.hideBar) showSearch(false);
};

/**
 * Refreshes what is installed after an install.
 *
 * @param instanceId the instance the project was installed into
 */
const onInstalled = (instanceId: string): void => {
  if (instanceId === target.value) {
    void loadInstalled();
  }
};

watch([kind, target], () => void loadInstalled(), {immediate: true});

/** The text the filters are searched for. */
const filterText = ref("");

/** Which cards the user folded or unfolded, cards that aren't in here use their default. */
const openState = reactive<Record<string, boolean>>({});

/** @returns `true` if the card is unfolded: all cards but the Minecraft versions start unfolded */
const isOpen = (id: string): boolean => openState[id] ?? !id.startsWith("versions");

/** @returns the cards with the options that match the filter text, without cards that have none */
const visibleGroups = computed<FilterGroup[]>(() => {
  const needle: string = filterText.value.trim().toLowerCase();
  return groups.value
      .map((group: FilterGroup): FilterGroup => ({
        ...group,
        options: needle ? group.options.filter((option: FilterOption) => option.label.toLowerCase().includes(needle)) : group.options,
      }))
      .filter((group: FilterGroup): boolean => group.options.length > 0);
});

/**
 * @param group a card
 * @returns its title in the language of the app
 */
const groupTitle = (group: FilterGroup): string => te(`pages.search.cards.${group.id}`) ? t(`pages.search.cards.${group.id}`) : group.title;

/** @returns the active sources as the cards need them for their dots */
const dotSources = computed(() => activeSources.value.map((source: SearchSource) => ({id: source.id, name: source.name, color: source.color})));

/** @returns the number of selected options */
const selectedCount = computed<number>(() => Object.values(selection.value).reduce((sum: number, keys: string[]) => sum + keys.length, 0));

/** @returns the sources that failed, with what they said */
const failedSources = computed(() => SEARCH_SOURCES.filter((source: SearchSource) => errors[source.id] !== null));

/** The scrolling area of the results. */
const scroller = ref<HTMLElement | null>(null);

/** How close to the end of the results the next page is loaded, in pixels. */
const LOAD_DISTANCE = 300;

/** Loads the next page if the end of the results is near, or if they don't fill the area. */
const loadIfNear = (): void => {
  const area: HTMLElement | null = scroller.value;
  if (area && area.scrollHeight - area.scrollTop - area.clientHeight < LOAD_DISTANCE) {
    void loadMore();
  }
};

watch([hits, hasMore], () => void nextTick(loadIfNear));

const closable = ref(!props.fix);
const animate = ref(props.transition);
const show = ref(props.opened);
const showSearch = (show_:boolean) => {
  show.value = show_;
}

/** How long the closing animation of the search takes, in milliseconds; the page stays that long. */
const CLOSE_DURATION = 250;

/** `true` while the search fades out after it was closed. */
const closing = ref(false);
let closeTimer: number | undefined;

watch(show, (now, before) => {
  window.clearTimeout(closeTimer);
  closing.value = false;
  if (before && !now && animate.value) {
    closing.value = true;
    closeTimer = window.setTimeout(() => closing.value = false, CLOSE_DURATION);
  }
});

watch(show, (now: boolean) => {
  if (now) {
    activate();
  }
}, {immediate: true});

onBeforeUnmount(() => window.clearTimeout(closeTimer));

const emit = defineEmits<{
  /** The user closed the search. */
  closed: [];
}>();

watch(show, (now: boolean, before: boolean) => {
  if (before && !now) emit("closed");
});

/**
 * Opens the search with a preset, for example from the content of an instance.
 *
 * @param preset   kind, text, sort and option keys
 * @param instance the instance to install into, `null` to ask on every install
 */
const open = (preset: SearchParams, instance: string | null): void => {
  applyPreset(preset);
  target.value = instance;
  animate.value = props.transition;
  show.value = true;
};

defineExpose({open});

const namesTab = () => show.value && !props.fix;
useTabTitle(() => namesTab() ? t("pages.search.title") : null, () => namesTab() ? "icon-search" : null);

watch(() => props.opened, () => {
  animate.value = true;
  show.value = props.opened;
});

watch(() => props.transition, () => {
  animate.value = props.transition;
});

watch(() => props.fix, () => {
  closable.value = !props.fix;
});
</script>

<template>
  <div v-if="show || closing || !hideBar" class="search-bar absolute z-2 flex justify" :class="[show ? 'search-header' : 'search-input', {animate, closing}]">
    <input type="text" class="zyn-input" :class="closable ? 'mr-8' : ''" v-model="query" @keydown.enter="searchNow()" @click="showSearch(true)" @input="showSearch(true)" :placeholder="t('pages.search.placeholder')">
    <button class="zyn-btn compact transparent absolute right-0 hover-danger" v-if="show && closable" @click="showSearch(false)"><i class="bi bi-x-lg"/></button>
  </div>
  <div v-if="show || closing" class="search absolute left-0 top-0 w-full h-full z-1" :class="[animate ? 'animate' : '', {closing: closing && !show}]">
    <div class="search-layer"></div>
    <div class="flex h-full w-full overflow-hidden">
      <DesktopSideMenu class="h-full settings-menu small zyn-ov-brighter active" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
        <template #top>
          <div class="flex items-center">
            <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
              {{ t("pages.search.title") }}
            </strong>
          </div>
        </template>
        <template #center>
          <div class="flex flex-col h-full w-full pt-2 overflow-hidden overflow-y-auto" data-gamepad-zone="settings-menu" data-gamepad-tabs="page">
            <div style="border-bottom: 1px solid var(--zyn-ov-brighter-200);">
              <input type="text" v-model="filterText" class="zyn-btn darker compact outline-none w-full search-filter" :placeholder="t('pages.search.menu.searchFilters')">
              <select v-if="!hideBar" v-model="kind" class="zyn-select search-select">
                <option v-for="type_ in PROJECT_KINDS" :key="type_" :value="type_">
                  {{ t("pages.search.menu." + type_) }}
                </option>
              </select>
              <select v-model="sort" class="zyn-select search-select">
                <option v-for="key in SORT_KEYS" :key="key" :value="key">{{ t("pages.search.sort." + key) }}</option>
              </select>
            </div>
            <div class="search-menu-scroll flex flex-col gap-2 h-full w-full overflow-hidden overflow-y-auto p-2">
              <Card style="flex-shrink: 0;" class="zyn-br-md">
                <div class="flex flex-col gap-1 p-2 pt-0.75">
                  <strong>{{ t("pages.search.menu.sources") }}</strong>
                  <div v-for="source in SEARCH_SOURCES" :key="source.id" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center">
                    <span class="flex items-center gap-2"><i class="source-dot" :style="{background: source.color}"/>{{ source.name }}</span>
                    <input type="checkbox" class="zyn-switch" :checked="enabled[source.id] && source.supports(kind)" :disabled="!source.supports(kind)" :title="source.supports(kind) ? '' : t('pages.search.sources.unsupported')" @change="setEnabled(source.id, ($event.target as HTMLInputElement).checked)">
                  </div>
                  <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center" style="opacity: 0.5;" :title="t('pages.search.sources.soon')">
                    <span class="flex items-center gap-2"><i class="source-dot" style="background: var(--zyn-accent);"/>NEX (Official)</span>
                    <input type="checkbox" class="zyn-switch" disabled>
                  </div>
                </div>
              </Card>
              <button v-if="selectedCount > 0" type="button" class="zyn-btn compact darker" style="flex-shrink: 0;" @click="clearSelection()">
                {{ t("pages.search.menu.clearFilters", {count: selectedCount}) }}
              </button>
              <SearchFilterCard class="zyn-br-md" v-for="group in visibleGroups" :key="group.id" :title="groupTitle(group)" :options="group.options" :selected="selection[group.id] ?? []" :open="isOpen(group.id)" :force-open="filterText.trim() !== ''" :sources="dotSources" :max-height="group.id.startsWith('versions') ? 14 : 0" @update:open="openState[group.id] = $event" @toggle="toggleOption(group.id, $event)"/>
              <div v-if="loadingFilters" class="search-note">{{ t("pages.search.states.loadingFilters") }}</div>
            </div>
          </div>
        </template>
      </DesktopSideMenu>
      <div class="flex flex-col w-full h-full overflow-hidden">
        <div class="search-menu flex items-center gap-2">
          <div class="zyn-segmented">
            <button :class="viewType === 'list' ? 'active' : ''" @click="setViewType('list')">
              <i class="bi bi-list-ul"/>
            </button>
            <button :class="viewType === 'grid' ? 'active' : ''" @click="setViewType('grid')">
              <i class="bi bi-grid"/>
            </button>
          </div>
          <span v-if="target" class="search-target zyn-br-md flex items-center gap-2 px-2 absolute ml-20"><i class="bi bi-collection"/><span class="truncate">{{ t("install.target", {name: targetInstance?.name ?? target}) }}</span><button type="button" class="zyn-btn compact transparent" v-tooltip="t('install.clearTarget')" @click="clearTarget"><i class="bi bi-x-lg"/></button></span>
        </div>
        <div ref="scroller" class="search-results-scroll flex-1 min-h-0 overflow-hidden overflow-y-auto" data-gamepad-zone="search-results" data-gamepad-tabs="page" @scroll.passive="loadIfNear">
        <div v-for="source in failedSources" :key="source.id" class="search-error">
          <i class="bi bi-exclamation-triangle"/> {{ t("pages.search.states.sourceFailed", {source: source.name}) }} </div>
        <SearchResult :hits="hits" :view-type="viewType" :kind="kind" :instance="target" :installed="installed" @installed="onInstalled"/>
        <div v-if="loading || loadingFilters" class="search-note">{{ t("pages.search.states.loading") }}</div>
        <div v-else-if="activeSources.length === 0" class="search-note">{{ t("pages.search.states.noSources") }}</div>
        <div v-else-if="hits.length === 0 && failedSources.length === 0" class="search-note">{{ t("pages.search.states.empty") }}</div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* The same layers as the content area of the PrimaryFrame: background, the app layer, the body at half strength. */
.search {
  background: var(--zyn-background);
  overflow: hidden;
}

.search-menu {
  position: relative;
  flex-shrink: 0;
  background: var(--zyn-background-bright);
  border-bottom: 1px solid var(--zyn-border);
  padding: 0.275rem;
}

.search-target {
  min-width: 0;
  max-width: min(50%, calc(100% - 28rem));
  height: 2rem;
  background: var(--zyn-ov-darker-200);
  font-size: 0.8rem;
}

.search-select.zyn-select {
  width: calc(100% - 1rem);
  margin: 0 0.5rem 0.5rem;
  border: none;
  height: 2rem;
  padding: 0 2rem 0 1rem;
  background-color: var(--zyn-ov-brighter-100);
  transition: background-color 0.15s ease;
}

body .side-menu .search-filter.zyn-btn.compact {
  width: calc(100% - 1rem);
  margin: 0 0.5rem 0.5rem;
  padding: 0.4rem 1rem;
  justify-content: flex-start;
}

.search-select.zyn-select:hover {
  background-color: var(--zyn-ov-brighter-200);
}

.search-menu-scroll {
  scrollbar-gutter: stable;
  padding-right: 3px;
}

.search-menu-scroll::-webkit-scrollbar {
  width: 5px;
}

.search-menu-scroll::-webkit-scrollbar-thumb {
  border-width: 1px;
}

.search-results-scroll {
  scrollbar-gutter: stable;
}

.search-results-scroll::-webkit-scrollbar {
  width: 5px;
}

.search-results-scroll::-webkit-scrollbar-thumb {
  border-width: 1px;
}

.search-results-scroll :deep(.results) {
  padding-right: 3px;
}

.search-results-scroll .search-error {
  margin-right: 3px;
}

.search-note {
  padding: 1rem;
  text-align: center;
  opacity: 0.65;
  font-size: 0.85rem;
}

.search-error {
  margin: 0.5rem 0.5rem 0;
  padding: 0.4rem 0.75rem;
  border-radius: var(--zyn-br-md);
  background: var(--zyn-danger-trans);
  font-size: 0.85rem;
}

.source-dot {
  display: inline-block;
  width: 0.45rem;
  height: 0.45rem;
  border-radius: 50%;
  flex-shrink: 0;
}

.search.animate {
  animation: fadeIn 0.25s ease forwards;
}

.search-bar {
  pointer-events: none;
}

.search-bar > * {
  pointer-events: auto;
}

.search.closing {
  animation: fadeOut 0.25s ease forwards;
  pointer-events: none;
}

.search-header {
  top: 0.275rem;
  right: 0.275rem;

  .zyn-btn {
    top: -1px;
    scale: 0.95;
  }

  input {
    width: 20rem;
    margin-right: 2.25rem;
  }
}

.search-input {
  padding: 0.5rem;
  margin: 1rem;
  right: 0.75rem;

  input {
    width: 12rem;
  }
}

.search-header.animate {
  animation: moveIn 0.15s ease forwards;

  input {
    animation: widen 0.15s ease forwards;
  }
}

.search-input.closing {
  animation: moveOut 0.15s ease forwards;

  input {
    animation: shrink 0.15s ease forwards;
  }
}

.search-layer {
  position: absolute;
  inset: 0;
  z-index: -1;
  background: var(--zyn-background-app);
}

.search-layer::after {
  content: "";
  position: absolute;
  inset: 0;
  background: var(--zyn-background-body);
  opacity: 0.5;
}

@keyframes moveIn {
  from {
    padding: 0.5rem;
    margin: 1rem;
    right: 0.75rem;
  }

  to {
    padding: 0;
    margin: 0;
    top: 0.275rem;
    right: 0.275rem;
  }
}

@keyframes moveOut {
  from {
    padding: 0;
    margin: 0;
    top: 0.275rem;
    right: 0.275rem;
  }

  to {
    padding: 0.5rem;
    margin: 1rem;
    top: 0;
    right: 0.75rem;
  }
}

@keyframes shrink {
  from {
    width: 20rem;
  }

  to {
    width: 12rem;
  }
}

@keyframes fadeOut {
  from {
    opacity: 1;
  }

  to {
    opacity: 0;
  }
}

@keyframes widen {
  from {
    width: 12rem;
  }

  to {
    width: 20rem;
  }
}
</style>
