<script setup lang="ts">
import {computed, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {hasBackend} from "../../../assets/zyneon/scripts/api";
import {ContextMenu, type ContextMenuEntry} from "../../../assets/zyneon/scripts/contextMenu";
import {copyPicture, pictureDataUrl, savePicture, type PictureSource} from "../../../assets/zyneon/scripts/content";

/** A picture of the viewer. */
interface ViewerImage {
  /** The address of the picture, `null` while it is not loaded yet. */
  src: string | null;
  /** The title, may be empty. */
  title: string;
  /** The file name suggested when the picture is saved, the title or "picture" if omitted. */
  name?: string;
  /** Where the backend reads the picture from when it is saved, a `data:` URL of {@link src} is sent if omitted. */
  source?: PictureSource;
}

const props = defineProps<{
  /** The pictures that can be browsed. */
  items: ViewerImage[];
  /** The index of the shown picture. */
  index: number;
  /** Offers to delete the picture in the context menu. */
  deletable?: boolean;
  /** Offers to use the picture as background in the context menu. */
  background?: boolean;
  /** A short note of the page after an action, `null` without one. */
  message?: string | null;
}>();

const emit = defineEmits<{
  /** The viewer was closed. */
  close: [];
  /** Another picture is shown. */
  "update:index": [index: number];
  /** A picture without `src` is shown and should be loaded. */
  request: [index: number];
  /** Delete was chosen in the context menu. */
  delete: [index: number];
  /** Use as background was chosen in the context menu. */
  background: [index: number];
}>();

const {t} = useI18n();

/** The smallest and largest zoom. */
const MIN_SCALE = 1;
const MAX_SCALE = 8;

/** The zoom, `1` fits the picture into the window. */
const scale = ref(1);
/** The shift of the picture in pixels. */
const shiftX = ref(0);
const shiftY = ref(0);
/** The stage the picture lies on. */
const stage = ref<HTMLElement | null>(null);
/** The pointer that drags the picture, `null` while nothing is dragged. */
let drag: { id: number; x: number; y: number } | null = null;
/** `true` while the picture is dragged. */
const dragging = ref(false);

/** A short note after copying or saving, `null` without one. */
const note = ref<string | null>(null);
/** Hides {@link note} again. */
let noteTimer: number | undefined;

/** @returns the note that is shown, the own one first */
const shownNote = computed<string | null>(() => note.value ?? props.message ?? null);

/**
 * Shows a short note for a few seconds.
 *
 * @param text the note
 */
const showNote = (text: string): void => {
  window.clearTimeout(noteTimer);
  note.value = text;
  noteTimer = window.setTimeout(() => note.value = null, 2500);
};

/** Copies the shown picture to the clipboard. */
const copyShown = async (): Promise<void> => {
  const src: string | null | undefined = current.value?.src;
  const copied: boolean = !!src && await copyPicture(src);
  showNote(t(copied ? "viewer.copied" : "viewer.copyFailed"));
};

/** Lets the user save the shown picture with the save dialog. */
const saveShown = async (): Promise<void> => {
  const shown: ViewerImage | null = current.value;
  const data: string | null = shown && !shown.source && shown.src ? await pictureDataUrl(shown.src) : null;
  const source: PictureSource | null = shown?.source ?? (data ? {data} : null);
  if (!shown || !source) {
    showNote(t("viewer.saveFailed"));
    return;
  }
  try {
    const saved: string | null = await savePicture(shown.name || shown.title || "picture", source);
    if (saved) showNote(t("viewer.saved", {name: saved}));
  } catch {
    showNote(t("viewer.saveFailed"));
  }
};

/**
 * Opens the context menu of the picture.
 *
 * @param event the right click
 */
const onContextMenu = (event: MouseEvent): void => {
  const index: number = props.index;
  const entries: ContextMenuEntry[] = [
    {id: "viewer-copy", labelKey: "viewer.copy", icon: "icon-clipboard", action: () => void copyShown()},
    {id: "viewer-save", labelKey: "viewer.save", icon: "icon-download", visible: hasBackend(), action: () => void saveShown()}
  ];
  if (props.background || props.deletable) entries.push({separator: true});
  if (props.background) {
    entries.push({id: "viewer-background", labelKey: "viewer.background", icon: "icon-wallpaper", action: () => emit("background", index)});
  }
  if (props.deletable) {
    entries.push({id: "viewer-delete", labelKey: "viewer.delete", icon: "icon-trash-2", danger: true, action: () => emit("delete", index)});
  }
  ContextMenu.openAt(event.clientX, event.clientY, entries);
};

/** @returns the shown picture */
const current = computed<ViewerImage | null>(() => props.items[props.index] ?? null);

/** Shows the picture fitted into the window. */
const reset = (): void => {
  scale.value = 1;
  shiftX.value = 0;
  shiftY.value = 0;
};

/**
 * Zooms around a point of the stage.
 *
 * @param factor how much to zoom, above `1` zooms in
 * @param x      the point, relative to the centre of the stage
 * @param y      the point, relative to the centre of the stage
 */
const zoomAt = (factor: number, x: number = 0, y: number = 0): void => {
  const next: number = Math.min(MAX_SCALE, Math.max(MIN_SCALE, scale.value * factor));
  if (next === MIN_SCALE) {
    reset();
    return;
  }
  const ratio: number = next / scale.value;
  shiftX.value = x - (x - shiftX.value) * ratio;
  shiftY.value = y - (y - shiftY.value) * ratio;
  scale.value = next;
};

/**
 * @param event a pointer or wheel event
 * @returns the point of the event relative to the centre of the stage
 */
const relative = (event: MouseEvent): { x: number; y: number } => {
  const box: DOMRect | undefined = stage.value?.getBoundingClientRect();
  if (!box) return {x: 0, y: 0};
  return {x: event.clientX - box.left - box.width / 2, y: event.clientY - box.top - box.height / 2};
};

/**
 * @param event the wheel event
 */
const onWheel = (event: WheelEvent): void => {
  event.preventDefault();
  const point = relative(event);
  zoomAt(event.deltaY < 0 ? 1.2 : 1 / 1.2, point.x, point.y);
};

/**
 * Zooms in at the point or back to fit.
 *
 * @param event the double click
 */
const onDoubleClick = (event: MouseEvent): void => {
  if (scale.value > 1) {
    reset();
    return;
  }
  const point = relative(event);
  zoomAt(2.5, point.x, point.y);
};

/**
 * @param event the pointer that starts dragging
 */
const onPointerDown = (event: PointerEvent): void => {
  if (scale.value <= 1 || event.button !== 0) return;
  drag = {id: event.pointerId, x: event.clientX, y: event.clientY};
  dragging.value = true;
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
};

/**
 * @param event the moving pointer
 */
const onPointerMove = (event: PointerEvent): void => {
  if (!drag || drag.id !== event.pointerId) return;
  shiftX.value += event.clientX - drag.x;
  shiftY.value += event.clientY - drag.y;
  drag = {id: event.pointerId, x: event.clientX, y: event.clientY};
};

/** Stops dragging. */
const onPointerUp = (): void => {
  drag = null;
  dragging.value = false;
};

/**
 * Shows another picture; at the ends it starts over.
 *
 * @param direction `1` for the next, `-1` for the previous picture
 */
const step = (direction: number): void => {
  const count: number = props.items.length;
  if (count < 2) return;
  emit("update:index", (props.index + direction + count) % count);
};

/**
 * @param event a pressed key
 */
const onKey = (event: KeyboardEvent): void => {
  if (event.key === "Escape") {
    emit("close");
  } else if (event.key === "ArrowRight") {
    step(1);
  } else if (event.key === "ArrowLeft") {
    step(-1);
  } else if (event.key === "+" || event.key === "=") {
    zoomAt(1.25);
  } else if (event.key === "-") {
    zoomAt(1 / 1.25);
  } else if (event.key === "0") {
    reset();
  } else {
    return;
  }
  event.preventDefault();
  event.stopPropagation();
};

watch(() => props.index, () => {
  reset();
  if (current.value && current.value.src === null) emit("request", props.index);
}, {immediate: true});

onMounted(() => window.addEventListener("keydown", onKey, true));
onBeforeUnmount(() => {
  window.removeEventListener("keydown", onKey, true);
  window.clearTimeout(noteTimer);
});
</script>

<template>
  <Teleport to="body">
    <div class="image-viewer" role="dialog" aria-modal="true" data-gamepad-ignore @click.self="emit('close')">
      <div class="image-viewer-bar">
        <span class="image-viewer-title">{{ current?.title }}</span>
        <span v-if="items.length > 1" class="image-viewer-count">{{ index + 1 }} / {{ items.length }}</span>
        <span v-if="shownNote" class="image-viewer-note" role="status">{{ shownNote }}</span>
        <span class="grow"></span>
        <button type="button" class="image-viewer-button" v-tooltip="t('viewer.zoomOut')" @click="zoomAt(1 / 1.25)"><i class="icon-zoom-out"></i></button>
        <button type="button" class="image-viewer-zoom" v-tooltip="t('viewer.fit')" @click="reset">{{ Math.round(scale * 100) }} %</button>
        <button type="button" class="image-viewer-button" v-tooltip="t('viewer.zoomIn')" @click="zoomAt(1.25)"><i class="icon-zoom-in"></i></button>
        <button type="button" class="image-viewer-button" v-tooltip="t('viewer.close')" @click="emit('close')"><i class="icon-x"></i></button>
      </div>
      <div ref="stage" class="image-viewer-stage" @click.self="emit('close')" @wheel="onWheel">
        <img v-if="current?.src" :key="current.src" :src="current.src" :alt="current.title" draggable="false" class="image-viewer-image" :class="{zoomed: scale > 1, dragging: dragging}" :style="{transform: `translate(${shiftX}px, ${shiftY}px) scale(${scale})`}" @dblclick="onDoubleClick" @pointerdown="onPointerDown" @pointermove="onPointerMove" @pointerup="onPointerUp" @pointercancel="onPointerUp" @contextmenu.prevent="onContextMenu">
        <i v-else class="icon-refresh-cw image-viewer-spin"></i>
      </div>
      <button v-if="items.length > 1" type="button" class="image-viewer-step left" v-tooltip="t('viewer.previous')" @click="step(-1)"><i class="icon-chevron-left"></i></button>
      <button v-if="items.length > 1" type="button" class="image-viewer-step right" v-tooltip="t('viewer.next')" @click="step(1)"><i class="icon-chevron-right"></i></button>
    </div>
  </Teleport>
</template>

<style scoped>
.image-viewer {
  position: fixed;
  inset: 0;
  z-index: 9000;
  display: flex;
  flex-direction: column;
  background: rgba(0, 0, 0, 0.88);
  color: #fff;
  animation: image-viewer-in 0.15s ease-out;
}

@keyframes image-viewer-in {
  from {
    opacity: 0;
  }
}

.image-viewer-bar {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.5rem 0.75rem;
  background: linear-gradient(rgba(0, 0, 0, 0.6), transparent);
}

.image-viewer-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 600;
}

.image-viewer-count {
  font-size: 0.85rem;
  opacity: 0.7;
}

.image-viewer-note {
  padding: 0.15rem 0.6rem;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.12);
  font-size: 0.8rem;
}

.image-viewer-button,
.image-viewer-zoom {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 2rem;
  height: 2rem;
  padding: 0 0.4rem;
  border: none;
  border-radius: 0.5rem;
  background: rgba(255, 255, 255, 0.08);
  color: inherit;
  cursor: pointer;
}

.image-viewer-zoom {
  min-width: 3.5rem;
  font-size: 0.8rem;
}

.image-viewer-button:hover,
.image-viewer-zoom:hover {
  background: rgba(255, 255, 255, 0.18);
}

.image-viewer-stage {
  position: relative;
  flex: 1 1 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 0;
  overflow: hidden;
  padding: 0 4rem 1rem;
}

.image-viewer-image {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
  user-select: none;
  cursor: zoom-in;
  transition: transform 0.08s ease-out;
}

.image-viewer-image.zoomed {
  cursor: grab;
}

.image-viewer-image.dragging {
  cursor: grabbing;
  transition: none;
}

.image-viewer-step {
  position: absolute;
  top: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 2.75rem;
  height: 2.75rem;
  border: none;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
  font-size: 1.25rem;
  transform: translateY(-50%);
  cursor: pointer;
}

.image-viewer-step:hover {
  background: rgba(255, 255, 255, 0.22);
}

.image-viewer-step.left {
  left: 0.75rem;
}

.image-viewer-step.right {
  right: 0.75rem;
}

.image-viewer-spin {
  font-size: 1.75rem;
  animation: image-viewer-spin 1s linear infinite;
}

@keyframes image-viewer-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
