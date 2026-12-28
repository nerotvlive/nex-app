<script setup lang="ts">
import {computed, onBeforeUnmount, onMounted, ref, watch, type ComponentPublicInstance} from "vue";
import {useI18n} from "vue-i18n";
import ImageViewer from "../../desktopelements/ImageViewer.vue";
import GalleryGrid from "../../gallery/GalleryGrid.vue";
import GalleryTile from "../../gallery/GalleryTile.vue";
import ContentConfirmDialog from "./ContentConfirmDialog.vue";
import {copyPicture, deleteContent, listScreenshots, openContentFolder, screenshotSource, screenshotUrl, useScreenshotAsImage, type ContentScreenshot} from "../../../../assets/zyneon/scripts/content";
import {refreshInstances, useInstances, type LocalInstance} from "../../../../assets/zyneon/scripts/instances";
import {thumbnailUrl} from "../../../../assets/zyneon/scripts/thumbnails";
import {releaseUrl} from "../../../../assets/zyneon/scripts/localFiles";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
}>();

const {t, d} = useI18n();

/** The screenshots, `null` until they are loaded. */
const screenshots = ref<ContentScreenshot[] | null>(null);
/** Small previews by file name, as object URLs; `null` while loading or if the picture is missing. */
const thumbs = ref<Record<string, string | null>>({});
/** Full pictures for the viewer by file name (files of the app scheme or object URLs), only the last few are kept. */
const full = ref<Record<string, string | null>>({});
/** The file names of the full pictures, the oldest first. */
let fullOrder: string[] = [];
/** How many full pictures the viewer keeps, the shown one and its neighbours. */
const MAX_FULL = 3;
/** How many tiles are drawn; more are added while scrolling. */
const limit = ref(120);
/** How many tiles are added at once. */
const PAGE = 120;
/** The picture shown in the viewer, `null` while it is closed. */
const viewing = ref<number | null>(null);
/** The screenshot that is about to be deleted. */
const deleting = ref<ContentScreenshot | null>(null);
/** The last error, `null` without one. */
const error = ref<string | null>(null);
/** A short note after an action, `null` without one. */
const notice = ref<string | null>(null);
/** A short note for the viewer after an action in it, `null` without one. */
const viewerMessage = ref<string | null>(null);

const {instances} = useInstances();

/** @returns `true` if the instance may change its pictures */
const editable = computed<boolean>(() => instances.value.find((entry: LocalInstance) => entry.id === props.instance)?.editable !== false);

/**
 * Copies a screenshot to the clipboard.
 *
 * @param shot the screenshot
 */
const copy = async (shot: ContentScreenshot): Promise<void> => {
  error.value = null;
  const data: string | null = full.value[shot.file] ?? await screenshotSource(props.instance, shot);
  const copied: boolean = data !== null && await copyPicture(data);
  if (copied) {
    notice.value = t("pages.library.instance.content.copied");
  } else {
    error.value = t("pages.library.instance.content.copyError");
  }
};

/**
 * Uses a screenshot as the background of the instance.
 *
 * @param shot the screenshot
 */
const useAsBackground = async (shot: ContentScreenshot): Promise<void> => {
  error.value = null;
  try {
    await useScreenshotAsImage(props.instance, shot.file, "background");
    await refreshInstances();
    notice.value = t("pages.library.instance.content.backgroundSet");
  } catch {
    error.value = t("pages.library.instance.content.actionError");
  }
  viewerMessage.value = error.value ?? notice.value;
};

/**
 * Asks to delete the picture of the viewer; the viewer closes, so the question can be seen.
 *
 * @param index the picture in the viewer
 */
const deleteFromViewer = (index: number): void => {
  const shot: ContentScreenshot | undefined = screenshots.value?.[index];
  viewing.value = null;
  if (shot) deleting.value = shot;
};

/** Watches which tiles are visible, so only those load their picture. */
let observer: IntersectionObserver | null = null;

/** @returns the pictures for the viewer */
const viewerItems = computed(() => (screenshots.value ?? []).map((shot: ContentScreenshot) => ({src: full.value[shot.file] ?? null, title: shot.file, name: shot.file, source: {id: props.instance, file: shot.file}})));

/** The tiles that are drawn. */
const shownShots = computed<ContentScreenshot[]>(() => (screenshots.value ?? []).slice(0, limit.value));

/** Loads the list of screenshots. */
const load = async (): Promise<void> => {
  try {
    screenshots.value = await listScreenshots(props.instance);
  } catch {
    error.value = t("pages.library.instance.content.loadError");
  }
};

/**
 * Loads the preview of a screenshot once; it is made from the full picture only the first time.
 *
 * @param shot the screenshot
 */
const loadThumb = (shot: ContentScreenshot): void => {
  if (shot.file in thumbs.value) return;
  thumbs.value = {...thumbs.value, [shot.file]: null};
  const instance = props.instance;
  const key = `${instance}/${shot.file}/${shot.modified}/${shot.size}`;
  void thumbnailUrl(key, () => screenshotSource(instance, shot)).then((url: string | null) => {
    if (instance !== props.instance) {
      if (url) URL.revokeObjectURL(url);
      return;
    }
    thumbs.value = {...thumbs.value, [shot.file]: url};
  });
};

/**
 * Loads a full picture for the viewer; the oldest one is dropped when more than a few are loaded.
 *
 * @param shot the screenshot
 */
const loadFull = (shot: ContentScreenshot): void => {
  const file: string = shot.file;
  if (file in full.value) return;
  fullOrder = [...fullOrder.filter((name: string) => name !== file), file];
  const next: Record<string, string | null> = {...full.value, [file]: null};
  while (fullOrder.length > MAX_FULL) {
    const dropped: string = fullOrder.shift()!;
    releaseUrl(next[dropped]);
    delete next[dropped];
  }
  full.value = next;
  const instance = props.instance;
  void screenshotUrl(instance, shot).then((url: string | null) => {
    if (instance === props.instance && file in full.value && full.value[file] === null) {
      full.value = {...full.value, [file]: url};
    } else {
      releaseUrl(url);
    }
  });
};

/** Gives back the memory of the previews and of the full pictures. */
const releaseThumbs = (): void => {
  for (const url of [...Object.values(thumbs.value), ...Object.values(full.value)]) releaseUrl(url);
  thumbs.value = {};
  full.value = {};
  fullOrder = [];
};

/** The element below the last tile; when it shows, more tiles are drawn. */
const sentinel = ref<HTMLElement | null>(null);

/**
 * @param tile a tile
 * @param file its file name
 */
const watchTile = (tile: Element | ComponentPublicInstance | null, file: string): void => {
  const element: Element | null = tile instanceof Element ? tile : (tile?.$el as Element | undefined) ?? null;
  if (!element || !observer || (element as HTMLElement).dataset.file === file) return;
  (element as HTMLElement).dataset.file = file;
  observer.observe(element);
};

/**
 * @param shot a screenshot
 * @returns when it was taken, in the language of the app
 */
const takenAt = (shot: ContentScreenshot): string => d(new Date(shot.modified), {year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit"});

/** Deletes the screenshot that was confirmed. */
const remove = async (): Promise<void> => {
  const shot: ContentScreenshot | null = deleting.value;
  deleting.value = null;
  if (!shot) return;
  try {
    const failed: string[] = await deleteContent(props.instance, "screenshots", [shot.file]);
    if (failed.length > 0) error.value = t("pages.library.instance.content.actionError");
  } catch {
    error.value = t("pages.library.instance.content.actionError");
  }
  await load();
};

/** Reloads when the window gets the focus, the game may have taken new screenshots. */
const onFocus = (): void => void load();

onMounted(() => {
  observer = new IntersectionObserver((entries: IntersectionObserverEntry[]) => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      if (entry.target === sentinel.value) {
        limit.value += PAGE;
        continue;
      }
      const file: string | undefined = (entry.target as HTMLElement).dataset.file;
      const shot = screenshots.value?.find((candidate: ContentScreenshot) => candidate.file === file);
      if (shot) {
        loadThumb(shot);
        observer?.unobserve(entry.target);
      }
    }
  }, {rootMargin: "300px"});
  watch(() => sentinel.value, (element, before) => {
    if (before) observer?.unobserve(before);
    if (element) observer?.observe(element);
  }, {immediate: true});
  window.addEventListener("focus", onFocus);
});

onBeforeUnmount(() => {
  observer?.disconnect();
  releaseThumbs();
  window.removeEventListener("focus", onFocus);
});

watch(() => props.instance, () => {
  screenshots.value = null;
  releaseThumbs();
  limit.value = PAGE;
  viewing.value = null;
  error.value = null;
  void load();
}, {immediate: true});
</script>

<template>
  <div class="flex flex-col gap-2">
    <div class="flex items-center gap-2">
      <span class="text-xs opacity-50 grow">{{ t('pages.library.instance.content.screenshotCount', {count: screenshots?.length ?? 0}) }}</span>
      <button type="button" class="zyn-btn compact darker" @click="openContentFolder(instance, 'screenshots')"><i class="icon-folder-open"></i>{{ t('pages.library.instance.content.openFolder') }}</button>
    </div>
    <p v-if="error" class="text-xs zyn-text-danger-alt" role="alert">{{ error }}</p>
    <p v-else-if="notice" class="text-xs opacity-70" role="status">{{ notice }}</p>
    <div v-if="!screenshots" class="flex justify-center p-6 opacity-50"><i class="icon-refresh-cw text-xl"></i></div>
    <div v-else-if="screenshots.length === 0" class="flex flex-col items-center gap-2 p-6 text-center opacity-50">
      <i class="icon-image text-3xl"></i>
      <span>{{ t('pages.library.instance.content.empty.gallery') }}</span>
    </div>
    <GalleryGrid v-else>
      <GalleryTile v-for="(shot, position) in shownShots" :key="shot.file" :ref="(tile) => watchTile(tile as ComponentPublicInstance | null, shot.file)" :src="thumbs[shot.file] ?? null" :alt="shot.file" :caption="takenAt(shot)" @open="viewing = position; viewerMessage = null; loadFull(shot)">
        <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.library.instance.content.copyPicture')" @click="copy(shot)"><i class="icon-clipboard"></i></button>
        <button type="button" class="zyn-btn compact transparent" :disabled="!editable" v-tooltip="editable ? t('pages.library.instance.content.useAsBackground') : t('pages.library.instance.content.useAsBackgroundLocked')" @click="useAsBackground(shot)"><i class="icon-wallpaper"></i></button>
        <button type="button" class="zyn-btn compact transparent hover-danger" v-tooltip="t('pages.library.instance.content.delete')" @click="deleting = shot"><i class="icon-trash-2"></i></button>
      </GalleryTile>
      <div v-if="screenshots.length > limit" ref="sentinel" class="gallery-more"><i class="icon-refresh-cw opacity-50"></i></div>
    </GalleryGrid>
    <ImageViewer v-if="viewing !== null" :items="viewerItems" :index="viewing" deletable :background="editable" :message="viewerMessage" @delete="deleteFromViewer" @background="(index: number) => screenshots && useAsBackground(screenshots[index]!)" @update:index="(index: number) => { viewing = index; viewerMessage = null; }" @request="(index: number) => screenshots && loadFull(screenshots[index]!)" @close="viewing = null"/>
    <ContentConfirmDialog v-if="deleting" :title="t('pages.library.instance.content.deleteScreenshotTitle')" :message="t('pages.library.instance.content.deleteConfirm', {name: deleting.file})" :confirm="t('pages.library.instance.content.delete')" @close="deleting = null" @confirm="remove"/>
  </div>
</template>

<style scoped>
.gallery-more {
  grid-column: 1 / -1;
  display: flex;
  justify-content: center;
  padding: 1rem;
}
</style>
