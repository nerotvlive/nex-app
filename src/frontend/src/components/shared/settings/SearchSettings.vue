<script setup lang="ts">
import {computed, reactive, ref} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {isApp} from "../../../assets/zyneon/scripts/shared";
import {
  addedSources,
  addSearchSource,
  changeSearchSource,
  removeSearchSource,
  type AddedSource,
} from "../../../assets/zyneon/scripts/search/sources";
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
  storedPaging,
  PAGING_KEY,
  PAGING_MODES,
  type PagingMode,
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
const sources = reactive<Partial<Record<SourceId, boolean>>>(storedSources());

/** @returns how many sources are switched on */
const enabledCount = computed<number>(() => SEARCH_SOURCES.filter((source) => sources[source.id] !== false).length);

/** The form of the dialog that adds or changes an index, `null` while it is closed. */
const form = ref<{ id: string | null; name: string; color: string; url: string; trusted: boolean } | null>(null);
/** `true` while the backend loads the new index. */
const saving = ref(false);
/** The error of the last try, empty without one. */
const formError = ref("");
/** The index whose removal is asked for, `null` without one. */
const removing = ref<AddedSource | null>(null);

/** Opens the dialog for a new index. */
function openAdd() {
  formError.value = "";
  form.value = {id: null, name: "", color: "#3b82f6", url: "", trusted: false};
}

/**
 * @param source an added index to change
 */
function openChange(source: AddedSource) {
  formError.value = "";
  form.value = {id: source.id, name: source.name, color: source.color, url: source.url, trusted: true};
}

/** Adds or changes the index of the dialog. */
async function saveForm() {
  const current = form.value;
  if (!current) return;
  saving.value = true;
  formError.value = "";
  try {
    if (current.id) {
      await changeSearchSource(current.id, current.name, current.color);
    } else {
      await addSearchSource(current.name, current.color, current.url);
    }
    form.value = null;
  } catch (reason) {
    const status: number = reason instanceof IpcError ? reason.status : 0;
    formError.value = t(status === 422 ? 'pages.settings.search.added.errors.noIndex' : status === 400 ? 'pages.settings.search.added.errors.invalid' : 'pages.settings.search.added.errors.failed');
  } finally {
    saving.value = false;
  }
}

/** Removes the index whose removal was asked for. */
async function confirmRemove() {
  const source = removing.value;
  removing.value = null;
  if (source) await removeSearchSource(source.id);
}

/** The category a search starts with. */
const kind = ref<ProjectKind>(storedKind());

/** The sort a search starts with. */
const sort = ref<SortKey>(storedSort());

/** The layout of the results. */
const viewType = ref<ViewType>(storedViewType());

/** How more results are loaded. */
const paging = ref<PagingMode>(storedPaging());

/**
 * @param value endless scrolling or pages
 */
function setPaging(value: PagingMode) {
  paging.value = value;
  localStorage.setItem(PAGING_KEY, value);
}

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
              <span class="opacity-50">{{ source.id.startsWith('zyndex-') ? t('pages.settings.search.added.source') : t('pages.settings.search.sources.source', {name: source.name}) }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" :checked="sources[source.id] !== false" :disabled="sources[source.id] !== false && enabledCount === 1" :aria-label="source.name" @change="setSource(source.id, ($event.target as HTMLInputElement).checked)">
            </div>
          </div>
        </div>
      </div>
    </Card>
    <Card v-if="isApp" border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-collection flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.search.added.title') }}</span>
          <button type="button" class="zyn-btn compact darker" @click="openAdd()"><i class="bi bi-plus-lg"></i>{{ t('pages.settings.search.added.add') }}</button>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.search.added.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <p v-if="addedSources.length === 0" class="py-2 opacity-50">{{ t('pages.settings.search.added.empty') }}</p>
          <div v-for="(source, index) in addedSources" :key="source.id" class="flex flex-col lg:justify-between lg:flex-row gap-2 py-2" :class="{'border-b': index < addedSources.length - 1}">
            <p class="min-w-0">
              <span class="text-base flex items-center gap-2"><span class="source-dot" :style="{background: source.color}"></span>{{ source.name }}</span>
              <span class="opacity-50 break-all">{{ source.url }}</span>
            </p>
            <div class="flex items-center justify-center gap-1 shrink-0">
              <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.settings.search.added.change')" @click="openChange(source)"><i class="bi bi-pencil"></i></button>
              <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.settings.search.added.remove')" @click="removing = source"><i class="bi bi-trash3"></i></button>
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
          <div class="flex flex-col lg:justify-between lg:flex-row gap-2 py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.search.defaults.paging.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.search.defaults.paging.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <div class="zyn-segmented">
                <button v-for="entry in PAGING_MODES" :key="entry" type="button" :class="{'active': paging === entry}" @click="setPaging(entry)"><i class="bi mr-1" :class="entry === 'scroll' ? 'bi-infinity' : 'bi-123'"></i>{{ t('pages.search.paging.' + entry) }}</button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </Card>
    <ModalDialog v-if="form" icon="bi bi-collection" :title="t(form.id ? 'pages.settings.search.added.changeTitle' : 'pages.settings.search.added.addTitle')" width="min(32rem, 92vw)" :draggable="false" :closable="!saving" fixed @close="form = null">
      <div class="flex flex-col gap-3 py-2">
        <div v-if="!form.id" class="source-warning zyn-br-md p-2 px-3 flex gap-3 items-start"><i class="bi bi-exclamation-triangle-fill"></i><span>{{ t('pages.settings.search.added.warning') }}</span></div>
        <label v-if="!form.id" class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.settings.search.added.url') }}</span><input v-model="form.url" class="zyn-input" type="url" maxlength="512" placeholder="https://example.github.io/repository/zyndex/index.json"></label>
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.settings.search.added.name') }}</span><input v-model="form.name" class="zyn-input" maxlength="32" :placeholder="form.id ? '' : t('pages.settings.search.added.namePlaceholder')"></label>
        <label class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2"><span>{{ t('pages.settings.search.added.color') }}</span><input v-model="form.color" type="color" class="source-color"></label>
        <label v-if="!form.id" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2"><span>{{ t('pages.settings.search.added.trust') }}</span><input v-model="form.trusted" type="checkbox" class="zyn-switch"></label>
        <p v-if="formError" class="text-xs zyn-text-danger-alt">{{ formError }}</p>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" :disabled="saving" @click="form = null">{{ t('pages.settings.search.added.cancel') }}</button>
          <button type="button" class="zyn-btn compact accent" :disabled="saving || (!form.id && (!form.trusted || form.url.trim() === '')) || (!!form.id && form.name.trim() === '')" @click="saveForm()"><i class="bi" :class="saving ? 'bi-arrow-repeat source-spin' : 'bi-check-lg'"></i>{{ t(form.id ? 'pages.settings.search.added.save' : 'pages.settings.search.added.add') }}</button>
        </div>
      </template>
    </ModalDialog>
    <ModalDialog v-if="removing" icon="bi bi-trash3" :title="t('pages.settings.search.added.removeTitle')" width="min(28rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="removing = null">
      <p class="py-2">{{ t('pages.settings.search.added.removeMessage', {name: removing.name}) }}</p>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" @click="removing = null">{{ t('pages.settings.search.added.cancel') }}</button>
          <button type="button" class="zyn-btn compact accent" @click="confirmRemove()"><i class="bi bi-trash3"></i>{{ t('pages.settings.search.added.remove') }}</button>
        </div>
      </template>
    </ModalDialog>
  </div>
</template>

<style scoped>
.source-dot {
  width: 0.625rem;
  height: 0.625rem;
  border-radius: 50%;
}

.source-warning {
  background: color-mix(in srgb, var(--zyn-warning, #f59e0b) 18%, transparent);
  border: 1px solid color-mix(in srgb, var(--zyn-warning, #f59e0b) 45%, transparent);
}

.source-warning i {
  color: var(--zyn-warning, #f59e0b);
}

.source-color {
  width: 2.5rem;
  height: 1.75rem;
  padding: 0;
  border: none;
  background: none;
  cursor: pointer;
}

.source-spin {
  display: inline-block;
  animation: source-spin 1s linear infinite;
}

@keyframes source-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
