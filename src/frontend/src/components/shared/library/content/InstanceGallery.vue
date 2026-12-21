<script setup lang="ts">
import {computed, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import ImageViewer from "../../desktopelements/ImageViewer.vue";
import ContentConfirmDialog from "./ContentConfirmDialog.vue";
import {copyPicture, deleteContent, listScreenshots, openContentFolder, screenshotData, useScreenshotAsImage, type ContentScreenshot} from "../../../../assets/zyneon/scripts/content";
import {refreshInstances, useInstances, type LocalInstance} from "../../../../assets/zyneon/scripts/instances";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
}>();

const {t, d} = useI18n();

/** The screenshots, `null` until they are loaded. */
const screenshots = ref<ContentScreenshot[] | null>(null);
/** Loaded pictures by file name. */
const pictures = ref<Record<string, string | null>>({});
/** The picture shown in the viewer, `null` while it is closed. */
const viewing = ref<number | null>(null);
/** The screenshot that is about to be deleted. */
const deleting = ref<ContentScreenshot | null>(null);
/** The last error, `null` without one. */
const error = ref<string | null>(null);
/** A short note after an action, `null` without one. */
const notice = ref<string | null>(null);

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
  const data: string | null = pictures.value[shot.file] ?? await screenshotData(props.instance, shot.file);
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
};

/** Watches which tiles are visible, so only those load their picture. */
let observer: IntersectionObserver | null = null;

/** @returns the pictures for the viewer */
const viewerItems = computed(() => (screenshots.value ?? []).map((shot: ContentScreenshot) => ({src: pictures.value[shot.file] ?? null, title: shot.file})));

/** Loads the list of screenshots. */
const load = async (): Promise<void> => {
  try {
    screenshots.value = await listScreenshots(props.instance);
  } catch {
    error.value = t("pages.library.instance.content.loadError");
  }
};

/**
 * Loads a picture once.
 *
 * @param file the file name
 */
const loadPicture = (file: string): void => {
  if (file in pictures.value) return;
  pictures.value = {...pictures.value, [file]: null};
  void screenshotData(props.instance, file).then((data: string | null) => pictures.value = {...pictures.value, [file]: data});
};

/**
 * @param element a tile
 * @param file    its file name
 */
const watchTile = (element: Element | null, file: string): void => {
  if (!element || !observer) return;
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
      const file: string | undefined = (entry.target as HTMLElement).dataset.file;
      if (entry.isIntersecting && file) {
        loadPicture(file);
        observer?.unobserve(entry.target);
      }
    }
  }, {rootMargin: "200px"});
  window.addEventListener("focus", onFocus);
});

onBeforeUnmount(() => {
  observer?.disconnect();
  window.removeEventListener("focus", onFocus);
});

watch(() => props.instance, () => {
  screenshots.value = null;
  pictures.value = {};
  viewing.value = null;
  error.value = null;
  void load();
}, {immediate: true});
</script>

<template>
  <div class="flex flex-col gap-2">
    <div class="flex items-center gap-2">
      <span class="text-xs opacity-50 grow">{{ t('pages.library.instance.content.screenshotCount', {count: screenshots?.length ?? 0}) }}</span>
      <button type="button" class="zyn-btn compact darker" @click="openContentFolder(instance, 'screenshots')"><i class="bi bi-folder2-open"></i>{{ t('pages.library.instance.content.openFolder') }}</button>
    </div>
    <p v-if="error" class="text-xs zyn-text-danger-alt" role="alert">{{ error }}</p>
    <p v-else-if="notice" class="text-xs opacity-70" role="status">{{ notice }}</p>
    <div v-if="!screenshots" class="flex justify-center p-6 opacity-50"><i class="bi bi-arrow-repeat text-xl"></i></div>
    <div v-else-if="screenshots.length === 0" class="flex flex-col items-center gap-2 p-6 text-center opacity-50">
      <i class="bi bi-image text-3xl"></i>
      <span>{{ t('pages.library.instance.content.empty.gallery') }}</span>
    </div>
    <div v-else class="gallery-grid">
      <div v-for="(shot, position) in screenshots" :key="shot.file" :ref="(element) => watchTile(element as Element | null, shot.file)" class="gallery-tile zyn-br-md">
        <button type="button" class="gallery-picture" @click="viewing = position; loadPicture(shot.file)">
          <img v-if="pictures[shot.file]" :src="pictures[shot.file]!" :alt="shot.file" draggable="false">
          <i v-else class="bi bi-image opacity-30"></i>
        </button>
        <div class="gallery-caption">
          <span class="truncate grow">{{ takenAt(shot) }}</span>
          <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.library.instance.content.copyPicture')" @click="copy(shot)"><i class="bi bi-clipboard"></i></button>
          <button type="button" class="zyn-btn compact transparent" :disabled="!editable" v-tooltip="editable ? t('pages.library.instance.content.useAsBackground') : t('pages.library.instance.content.useAsBackgroundLocked')" @click="useAsBackground(shot)"><i class="bi bi-image-alt"></i></button>
          <button type="button" class="zyn-btn compact transparent hover-danger" v-tooltip="t('pages.library.instance.content.delete')" @click="deleting = shot"><i class="bi bi-trash3"></i></button>
        </div>
      </div>
    </div>
    <ImageViewer v-if="viewing !== null" :items="viewerItems" :index="viewing" @update:index="(index: number) => viewing = index" @request="(index: number) => screenshots && loadPicture(screenshots[index].file)" @close="viewing = null"/>
    <ContentConfirmDialog v-if="deleting" :title="t('pages.library.instance.content.deleteScreenshotTitle')" :message="t('pages.library.instance.content.deleteConfirm', {name: deleting.file})" :confirm="t('pages.library.instance.content.delete')" @close="deleting = null" @confirm="remove"/>
  </div>
</template>

<style scoped>
.gallery-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(13rem, 1fr));
  gap: 0.5rem;
}

.gallery-tile {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
}

.gallery-picture {
  display: flex;
  align-items: center;
  justify-content: center;
  aspect-ratio: 16 / 9;
  padding: 0;
  border: none;
  background: var(--zyn-ov-darker-200);
  cursor: zoom-in;
  overflow: hidden;
}

.gallery-picture img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.2s ease;
}

.gallery-picture:hover img {
  transform: scale(1.04);
}

.gallery-caption {
  display: flex;
  align-items: center;
  gap: 0.25rem;
  padding: 0.15rem 0.25rem 0.15rem 0.6rem;
  font-size: 0.75rem;
  opacity: 0.8;
}

.gallery-caption span {
  flex: 1 1 auto;
}
</style>
