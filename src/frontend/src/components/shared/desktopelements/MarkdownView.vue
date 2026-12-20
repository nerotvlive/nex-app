<script setup lang="ts">
import {computed} from "vue";
import {renderMarkdown} from "../../../assets/zyneon/scripts/markdown";
import {openExternal} from "../../../assets/zyneon/scripts/shared";

const props = defineProps<{
  /** The Markdown text to show. */
  source: string;
}>();

/** The rendered text, HTML in the source is shown as text, see `renderMarkdown`. */
const html = computed(() => renderMarkdown(props.source));

/**
 * Opens links in the browser instead of inside the app.
 *
 * @param event a click inside the text
 */
function onClick(event: MouseEvent) {
  const link = (event.target as HTMLElement | null)?.closest("a");
  if (!link) {
    return;
  }
  event.preventDefault();
  const href = link.getAttribute("href");
  if (href) {
    openExternal(href);
  }
}
</script>

<template>
  <div class="markdown-view" v-html="html" @click="onClick"></div>
</template>

<style scoped>
.markdown-view {
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.markdown-view :deep(> :first-child) {
  margin-top: 0;
}

.markdown-view :deep(h1),
.markdown-view :deep(h2),
.markdown-view :deep(h3),
.markdown-view :deep(h4),
.markdown-view :deep(h5),
.markdown-view :deep(h6) {
  font-weight: 700;
  line-height: 1.3;
  margin: 1.25em 0 0.5em;
}

.markdown-view :deep(h1) {
  font-size: 1.6em;
}

.markdown-view :deep(h2) {
  font-size: 1.35em;
}

.markdown-view :deep(h3) {
  font-size: 1.15em;
}

.markdown-view :deep(p),
.markdown-view :deep(ul),
.markdown-view :deep(ol),
.markdown-view :deep(pre),
.markdown-view :deep(blockquote),
.markdown-view :deep(table) {
  margin: 0 0 0.85em;
}

.markdown-view :deep(ul) {
  list-style: disc;
  padding-left: 1.5em;
}

.markdown-view :deep(ol) {
  list-style: decimal;
  padding-left: 1.5em;
}

.markdown-view :deep(li > ul),
.markdown-view :deep(li > ol) {
  margin: 0.25em 0 0;
}

.markdown-view :deep(a) {
  color: var(--zyn-accent-alt);
  text-decoration: none;
  cursor: pointer;
}

.markdown-view :deep(a:hover) {
  color: var(--zyn-accent);
  text-decoration: underline;
}

.markdown-view :deep(code) {
  font-family: ui-monospace, monospace;
  font-size: 0.9em;
  padding: 0.1em 0.35em;
  border-radius: 0.3em;
  background: var(--zyn-ov-darker-200);
}

.markdown-view :deep(pre) {
  padding: 0.75em 1em;
  border-radius: 0.5em;
  background: var(--zyn-ov-darker-200);
  overflow-x: auto;
}

.markdown-view :deep(pre code) {
  padding: 0;
  background: none;
}

.markdown-view :deep(blockquote) {
  padding-left: 1em;
  border-left: 3px solid var(--zyn-border);
  opacity: 0.8;
}

.markdown-view :deep(hr) {
  margin: 1.25em 0;
  border: none;
  border-top: 1px solid var(--zyn-border);
}

.markdown-view :deep(img) {
  display: inline;
  vertical-align: middle;
  max-width: 100%;
  height: auto;
  border-radius: 0.5em;
}

.markdown-view :deep(iframe),
.markdown-view :deep(video) {
  display: block;
  max-width: 100%;
  border: none;
  border-radius: 0.5em;
}

.markdown-view :deep(iframe) {
  aspect-ratio: 16 / 9;
  height: auto;
}

.markdown-view :deep(table) {
  border-collapse: collapse;
  display: block;
  overflow-x: auto;
}

.markdown-view :deep(th),
.markdown-view :deep(td) {
  padding: 0.35em 0.75em;
  border: 1px solid var(--zyn-border);
  text-align: left;
}

.markdown-view :deep(th) {
  font-weight: 700;
  background: var(--zyn-ov-darker-100);
}
</style>
