<script setup lang="ts">
import {useI18n} from "vue-i18n";
import {onBeforeUnmount} from "vue";
import {useRouter} from "vue-router";
import {showOrOpenTab} from "../../../assets/zyneon/scripts/tabs";
import {isZyndexSource, prefetchResource, rememberPreview, resourcePath, SEARCH_SOURCES, shortAuthors, type ProjectKind, type SearchHit, type SearchSource, type SourceId, type SourceRef} from "../../../assets/zyneon/scripts/search";
import InstallButton from "../install/InstallButton.vue";

const {t, n} = useI18n();
const router = useRouter();

const props = withDefaults(defineProps<{
  /** The projects to show. */
  hits: SearchHit[]
  /** `list` shows one project per row, `grid` shows cards. */
  viewType: "list" | "grid"
  /** The kind of the projects. */
  kind?: ProjectKind
  /** The instance to install into, `null` to ask for one. */
  instance?: string | null
  /** The projects in the instance, as `source:projectId` keys. */
  installed?: Set<string>
}>(), {kind: "modpack", instance: null, installed: () => new Set<string>()});

const emit = defineEmits<{
  /** A project was installed into an instance. */
  installed: [instanceId: string]
}>();

/**
 * @param hit a project
 * @returns `true` if the project is in the instance at any of its sources
 */
const isInstalled = (hit: SearchHit): boolean => hit.sources.some((ref: SourceRef) => props.installed.has(`${ref.id}:${ref.projectId}`));

const COMPACT = new Intl.NumberFormat(undefined, {notation: "compact", maximumFractionDigits: 1});

/**
 * @param id a source
 * @returns the source
 */
const sourceOf = (id: SourceId): SearchSource => SEARCH_SOURCES.find((source: SearchSource) => source.id === id)!;

/**
 * Opens the project in an own tab of the app.
 *
 * @param hit a project
 */
const openInApp = (hit: SearchHit): void => {
  const first: SourceRef | undefined = hit.sources[0];
  if (!first) {
    return;
  }
  for (const ref of hit.sources) {
    rememberPreview(ref.id, ref.projectId, {title: hit.title, summary: hit.summary, iconUrl: hit.iconUrl, downloads: hit.downloads, authors: hit.authors, updated: hit.updated, url: ref.url});
  }
  void router.push(showOrOpenTab(resourcePath(hit.sources, {kind: props.kind, instance: props.instance})).path);
};

/**
 * Opens the project of a card on a double click or a middle click, unless the click was on a control inside the card.
 *
 * @param event the click
 * @param hit the project of the card
 */
const openFromCard = (event: MouseEvent, hit: SearchHit): void => {
  if (event.type === "auxclick" && event.button !== 1) {
    return;
  }
  const target: Element | null = event.target instanceof Element ? event.target : null;
  if (target?.closest("button, a, input, select, textarea")) {
    return;
  }
  event.preventDefault();
  openInApp(hit);
};

/** How long the pointer has to rest on a row before its project is prefetched, in milliseconds. */
const PREFETCH_DELAY = 250;

/** The timer of the row the pointer rests on, `null` if there is none. */
let prefetchTimer: ReturnType<typeof setTimeout> | null = null;

/**
 * Prefetches the project of a row once the pointer rests on it, so its page opens without waiting. Passing over rows
 * loads nothing.
 *
 * @param hit a project
 */
const prefetch = (hit: SearchHit): void => {
  cancelPrefetch();
  const first: SourceRef | undefined = hit.sources[0];
  if (first) {
    prefetchTimer = setTimeout(() => {
      prefetchTimer = null;
      prefetchResource(first.id, first.projectId);
    }, PREFETCH_DELAY);
  }
};

/** Stops waiting to prefetch the row the pointer left. */
const cancelPrefetch = (): void => {
  if (prefetchTimer !== null) {
    clearTimeout(prefetchTimer);
    prefetchTimer = null;
  }
};

/**
 * @param hit a project
 * @returns the source whose colour the install button wears
 */
const installSource = (hit: SearchHit): SearchSource => sourceOf(hit.sources[0]!.id);
onBeforeUnmount(cancelPrefetch);
</script>

<template>
  <div class="results" :class="viewType">
    <article v-for="hit in hits" :key="hit.key" class="result zyn-br-md" @pointerenter="prefetch(hit)" @pointerleave="cancelPrefetch()" @dblclick="openFromCard($event, hit)" @auxclick="openFromCard($event, hit)" @mousedown.middle.prevent>
      <div class="result-main">
        <div class="result-icon zyn-br-md">
          <img v-if="hit.iconUrl" :src="hit.iconUrl" alt="" loading="lazy">
          <i v-else class="icon-package"/>
        </div>
        <div class="result-body">
          <div class="result-title">
            <strong>{{ hit.title }}</strong>
            <span v-if="hit.authors.length > 0" class="result-author" v-tooltip="shortAuthors(hit.authors).more > 0 ? hit.authors.join(', ') : ''">{{ t("pages.search.results.by", {author: shortAuthors(hit.authors).shown}) }}<template v-if="shortAuthors(hit.authors).more > 0">{{ t("pages.resource.moreAuthors", {count: shortAuthors(hit.authors).more}) }}</template></span>
          </div>
          <p class="result-summary">{{ hit.summary }}</p>
          <div class="result-meta">
            <span v-if="hit.sources.some((ref) => !isZyndexSource(ref.id))" class="result-downloads" v-tooltip="n(hit.downloads)"><i class="icon-download"/> {{ COMPACT.format(hit.downloads) }}</span>
            <span v-for="source in hit.sources" :key="source.id" class="result-badge" :style="{background: sourceOf(source.id).color, color: sourceOf(source.id).textColor}">{{ sourceOf(source.id).name }}</span>
          </div>
        </div>
      </div>
      <div class="result-actions">
        <button type="button" class="result-action" v-tooltip="t('pages.search.results.openTab')" @click="openInApp(hit)"><i class="icon-app-window"/></button>
        <InstallButton class="result-action result-install" :style="{'--install-bg': installSource(hit).color, '--install-fg': installSource(hit).textColor}" :kind="kind" :source="hit.sources[0]!.id" :project-id="hit.sources[0]!.projectId" :title="hit.title" :icon-url="hit.iconUrl" :instance="instance" :installed="isInstalled(hit)" @installed="emit('installed', $event)"/>
      </div>
    </article>
  </div>
</template>

<style scoped>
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
  /* Cards outside the visible area are neither laid out nor drawn, a page with many results comes back quickly. */
  content-visibility: auto;
  contain-intrinsic-size: auto 4.5rem;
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

.result-action,
.result-actions :deep(.result-action) {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  height: 1.5rem;
  padding: 0 0.5rem;
  border: none;
  border-radius: calc(0.625 * var(--zyn-br, 1rem));
  background: var(--zyn-ov-darker-200);
  color: inherit;
  font-size: 0.75rem;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.result-action:hover:not(:disabled),
.result-actions :deep(.result-action:hover:not(:disabled)) {
  background: var(--zyn-ov-brighter-200);
}

.result-actions :deep(.result-install) {
  background: var(--install-bg);
  color: var(--install-fg);
  font-weight: 600;
}

.result-actions :deep(.result-install:hover:not(:disabled)) {
  background: var(--install-bg);
  filter: brightness(1.2);
}

.result-actions :deep(.result-install:disabled) {
  opacity: 0.55;
  cursor: not-allowed;
}

.result-actions :deep(.result-install.install-button-done) {
  background: var(--zyn-ov-darker-200);
  color: inherit;
  opacity: 1;
  cursor: pointer;
}

.results.grid .result {
  flex-direction: column;
  align-items: stretch;
  contain-intrinsic-size: auto 8rem;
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

.result-downloads {
  opacity: 0.75;
}

.result-badge {
  padding: 0 0.5rem;
  border-radius: 999px;
  font-size: 0.7rem;
  font-weight: 600;
  line-height: 1.25rem;
}
</style>
