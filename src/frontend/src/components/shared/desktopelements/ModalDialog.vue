<script setup lang="ts">
import {type ComponentPublicInstance, computed, nextTick, onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import Card from "./Card.vue";
import {lastPointerPosition, vDraggable} from "../../../assets/zyneon/scripts";

defineOptions({inheritAttrs: false});

const {t} = useI18n();

const props = withDefaults(defineProps<{
  /** The heading in the header. */
  title?: string
  /** An icon class shown before the title. */
  icon?: string
  /** Makes the dialog wider, for content with columns. */
  wide?: boolean
  /** Shows the dialog without a darkened backdrop in the top right, the page behind stays usable. */
  floating?: boolean
  /** Covers the whole window instead of the nearest positioned parent; the dialog is moved to the end of the page, so no transformed or blurred parent can catch it. */
  fixed?: boolean
  /** Lets the user move the dialog by its header. */
  draggable?: boolean
  /** Shows the close button in the header. */
  closable?: boolean
  /** Closes the dialog on a click on the backdrop. */
  closeOnBackdrop?: boolean
  /** Horizontal position of the dialog in pixels, kept inside the window. Centred if neither `x`, `y` nor `atPointer` is set. */
  x?: number
  /** Vertical position of the dialog in pixels, kept inside the window. */
  y?: number
  /** Opens the dialog next to the last pointer position, `x` and `y` take precedence per axis. */
  atPointer?: boolean
  /** Opens the dialog in the middle of the window, placed like `atPointer` (so it can be dragged from there), `x` and `y` take precedence per axis. */
  center?: boolean
  /** Width of the dialog as CSS value, for example `fit-content` or `30rem`, replaces a `w-*` class. */
  width?: string
  /** Height of the dialog as CSS value, replaces an `h-*` class. */
  height?: string
  /** Minimum width as CSS value. */
  minWidth?: string
  /** Maximum width as CSS value. */
  maxWidth?: string
  /** Minimum height as CSS value. */
  minHeight?: string
  /** Maximum height as CSS value. */
  maxHeight?: string
}>(), {
  wide: false,
  floating: false,
  fixed: false,
  draggable: true,
  closable: true,
  closeOnBackdrop: false,
  x: undefined,
  y: undefined,
  atPointer: false,
  center: false,
  width: undefined,
  height: undefined,
  minWidth: undefined,
  maxWidth: undefined,
  minHeight: undefined,
  maxHeight: undefined
});

const emit = defineEmits<{ (event: 'close'): void }>();

const EDGE_GAP = 8;
const POINTER_GAP = 4;

const backdrop = ref<HTMLElement | null>(null);
const card = ref<ComponentPublicInstance | null>(null);
const position = ref<{ left: number, top: number } | null>(null);
const positioned = computed(() => props.x !== undefined || props.y !== undefined || props.atPointer || props.center);

const sizeStyle = computed(() => {
  const size: Record<string, string> = {};
  if (props.width) size.width = props.width;
  if (props.height) size.height = props.height;
  if (props.minWidth) size.minWidth = props.minWidth;
  if (props.maxWidth) size.maxWidth = props.maxWidth;
  if (props.minHeight) size.minHeight = props.minHeight;
  if (props.maxHeight) size.maxHeight = props.maxHeight;
  return size;
});

const cardStyle = computed(() => {
  if (!positioned.value) return sizeStyle.value;
  if (!position.value) return {...sizeStyle.value, position: 'absolute', visibility: 'hidden'};
  return {...sizeStyle.value, position: 'absolute', left: `${position.value.left}px`, top: `${position.value.top}px`, margin: '0'};
});

function axis(anchor: number | undefined, size: number, start: number, end: number, fromPointer: boolean) {
  if (anchor === undefined) return start + (end - start - size) / 2;
  let value = fromPointer ? anchor + POINTER_GAP : anchor;
  if (fromPointer && value + size > end - EDGE_GAP && anchor - POINTER_GAP - size >= start + EDGE_GAP) {
    value = anchor - POINTER_GAP - size;
  }
  return Math.min(Math.max(value, start + EDGE_GAP), Math.max(start + EDGE_GAP, end - EDGE_GAP - size));
}

function place() {
  const element = card.value?.$el as HTMLElement | undefined;
  if (!element || !backdrop.value) return;
  const bounds = backdrop.value.getBoundingClientRect();
  const rect = element.getBoundingClientRect();
  const pointer = props.atPointer && !props.center ? lastPointerPosition() : null;
  const anchorX = props.x ?? pointer?.x;
  const anchorY = props.y ?? pointer?.y;
  position.value = {
    left: axis(anchorX, rect.width, bounds.left, bounds.right, props.x === undefined && pointer !== null) - bounds.left,
    top: axis(anchorY, rect.height, bounds.top, bounds.bottom, props.y === undefined && pointer !== null) - bounds.top
  };
}

onMounted(async () => {
  if (!positioned.value) return;
  await nextTick();
  place();
});
</script>

<template>
  <Teleport to="body" :disabled="!fixed">
    <div ref="backdrop" v-bind="$attrs" class="zyn-modal-backdrop zyn-blur settings" :class="{floating, fixed}" @pointerdown.self="closeOnBackdrop && emit('close')">
      <Card ref="card" v-draggable="draggable" background-override="var(--zyn-background)" class="zyn-modal" :class="{wide}" :style="cardStyle" role="dialog" aria-modal="true" border-override="none">
        <div class="zyn-modal-body p-2 px-4 zyn-background-brighter">
          <div v-if="title || $slots.header || closable">
            <div class="zyn-modal-header">
              <i v-if="icon" :class="icon"></i>
              <strong v-if="title">{{ title }}</strong>
              <slot name="header"></slot>
              <button v-if="closable" class="zyn-icon-btn small" v-tooltip="t('tooltips.close')" @click="emit('close')"><i class="icon-x"></i></button>
            </div>
          </div>
          <div class="zyn-modal-scroll">
            <div class="zyn-modal-content">
              <slot></slot>
            </div>
          </div>
          <div v-if="$slots.footer">
            <div class="zyn-modal-footer">
              <slot name="footer"></slot>
            </div>
          </div>
        </div>
      </Card>
    </div>
  </Teleport>
</template>
