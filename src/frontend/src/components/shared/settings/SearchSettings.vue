<script setup lang="ts">
import {reactive, ref} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {
  KIND_KEY,
  PROJECT_KINDS,
  SEARCH_SOURCES,
  SORT_KEY,
  SORT_KEYS,
  storedKind,
  storedSort,
  storedSources,
  storedViewType,
  storeSources,
  VIEW_KEY,
  type ProjectKind,
  type SortKey,
  type SourceId,
  type ViewType
} from "../../../assets/zyneon/scripts/search";

const {t} = useI18n();

/** The layouts of the results. */
const VIEW_TYPES: readonly ViewType[] = ["list", "grid"];

/** Which sources a new search asks. */
const sources = reactive<Record<SourceId, boolean>>(storedSources());

/** The category a search starts with. */
const kind = ref<ProjectKind>(storedKind());

/** The sort a search starts with. */
const sort = ref<SortKey>(storedSort());

/** The layout of the results. */
const viewType = ref<ViewType>(storedViewType());

/**
 * @param id      a source
 * @param enabled `true` to ask it
 */
function setSource(id: SourceId, enabled: boolean) {
  sources[id] = enabled;
  storeSources({...sources});
}

/**
 * @param value the category a search starts with
 */
function setKind(value: ProjectKind) {
  kind.value = value;
  localStorage.setItem(KIND_KEY, value);
}

/**
 * @param value the sort a search starts with
 */
function setSort(value: SortKey) {
  sort.value = value;
  localStorage.setItem(SORT_KEY, value);
}

/**
 * @param value the layout of the results
 */
function setViewType(value: ViewType) {
  viewType.value = value;
  localStorage.setItem(VIEW_KEY, value);
}
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-search flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.search.sources.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.search.sources.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div v-for="(source, index) in SEARCH_SOURCES" :key="source.id" class="flex flex-col lg:justify-between lg:flex-row py-2" :class="{'border-b': index < SEARCH_SOURCES.length - 1}">
            <p>
              <span class="text-base flex items-center gap-2"><span class="source-dot" :style="{background: source.color}"></span>{{ source.name }}</span>
              <span class="opacity-50">{{ t('pages.settings.search.sources.source', {name: source.name}) }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" :checked="sources[source.id]" :disabled="sources[source.id] && Object.values(sources).filter(Boolean).length === 1" :aria-label="source.name" @change="setSource(source.id, ($event.target as HTMLInputElement).checked)">
            </div>
          </div>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-sliders flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.search.defaults.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.search.defaults.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.search.defaults.kind.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.search.defaults.kind.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <select class="zyn-select" :value="kind" :aria-label="t('pages.settings.search.defaults.kind.title')" @change="setKind(($event.target as HTMLSelectElement).value as ProjectKind)">
                <option v-for="entry in PROJECT_KINDS" :key="entry" :value="entry">{{ t('pages.search.menu.' + entry) }}</option>
              </select>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.search.defaults.sort.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.search.defaults.sort.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <select class="zyn-select" :value="sort" :aria-label="t('pages.settings.search.defaults.sort.title')" @change="setSort(($event.target as HTMLSelectElement).value as SortKey)">
                <option v-for="entry in SORT_KEYS" :key="entry" :value="entry">{{ t('pages.search.sort.' + entry) }}</option>
              </select>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row gap-2 py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.search.defaults.view.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.search.defaults.view.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <div class="zyn-segmented">
                <button v-for="entry in VIEW_TYPES" :key="entry" type="button" :class="{'active': viewType === entry}" @click="setViewType(entry)"><i class="bi mr-1" :class="entry === 'list' ? 'bi-list-ul' : 'bi-grid'"></i>{{ t('pages.search.view.' + entry) }}</button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </Card>
  </div>
</template>

<style scoped>
.source-dot {
  width: 0.625rem;
  height: 0.625rem;
  border-radius: 50%;
}
</style>
