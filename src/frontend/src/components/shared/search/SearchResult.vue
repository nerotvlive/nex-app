<script setup lang="ts">
import {useI18n} from "vue-i18n";
import {openExternal} from "../../../assets/zyneon/scripts/shared";
import {SEARCH_SOURCES, type SearchHit, type SearchSource, type SourceId, type SourceRef} from "../../../assets/zyneon/scripts/search";

const {t, n} = useI18n();

defineProps<{
  /** The projects to show. */
  hits: SearchHit[]
  /** `list` shows one project per row, `grid` shows cards. */
  viewType: "list" | "grid"
}>();

const COMPACT = new Intl.NumberFormat(undefined, {notation: "compact", maximumFractionDigits: 1});

/**
 * @param id a source
 * @returns the source
 */
const sourceOf = (id: SourceId): SearchSource => SEARCH_SOURCES.find((source: SearchSource) => source.id === id)!;

/**
 * @param hit a project
 * @returns the page of the project at its first source
 */
const firstUrl = (hit: SearchHit): string => hit.sources[0]?.url ?? "";

/**
 * @param ref where the project can be opened
 * @param event the click, it must not open the project as well
 */
const openSource = (ref: SourceRef, event: Event): void => {
  event.stopPropagation();
  openExternal(ref.url);
};
</script>

<template>
  <div class="results" :class="viewType">
    <article v-for="hit in hits" :key="hit.key" class="result zyn-br-md" tabindex="0" @click="openExternal(firstUrl(hit))" @keydown.enter="openExternal(firstUrl(hit))">
      <div class="result-icon zyn-br-md">
        <img v-if="hit.iconUrl" :src="hit.iconUrl" alt="" loading="lazy">
        <i v-else class="bi bi-box-seam"/>
      </div>
      <div class="result-body">
        <div class="result-title">
          <strong>{{ hit.title }}</strong>
          <span v-if="hit.authors.length > 0" class="result-author">{{ t("pages.search.results.by", {author: hit.authors.join(", ")}) }}</span>
        </div>
        <p class="result-summary">{{ hit.summary }}</p>
        <div class="result-meta">
          <span class="result-downloads" :title="n(hit.downloads)"><i class="bi bi-download"/> {{ COMPACT.format(hit.downloads) }}</span>
          <button v-for="source in hit.sources" :key="source.id" type="button" class="result-badge" :style="{background: sourceOf(source.id).color, color: sourceOf(source.id).textColor}" :title="t('pages.search.results.openAt', {source: sourceOf(source.id).name})" @click="openSource(source, $event)">
            {{ sourceOf(source.id).name }}
          </button>
        </div>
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
  padding: 0.75rem;
  cursor: pointer;
  background: var(--zyn-ov-brighter-100);
  transition: var(--zyn-transition);
}

.result:hover,
.result:focus-visible {
  background: var(--zyn-ov-brighter-200);
  outline: none;
}

.results.grid .result {
  flex-direction: column;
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
  border: none;
  border-radius: 999px;
  font-size: 0.7rem;
  font-weight: 600;
  line-height: 1.25rem;
  cursor: pointer;
}

.result-badge:hover {
  filter: brightness(1.1);
}
</style>
