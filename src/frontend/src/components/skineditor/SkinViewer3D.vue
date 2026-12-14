<script setup lang="ts">
import {getLogger} from "../../assets/zyneon/scripts";
import {onBeforeUnmount, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import type {BackAccessory, Pose, SkinModel, SkinPreview, SkinSource} from "../../assets/zyneon/scripts/skineditor";
import {getLayout, loadCapeImage, loadSkinPreview} from "../../assets/zyneon/scripts/skineditor";
import {SkinRenderer3D, type TextureImage} from "../../assets/zyneon/scripts/skineditor/renderer3d.ts";
import {skinEditorSettings} from "../../assets/zyneon/scripts/skineditor/settings.ts";
import {CLICK_REACTIONS, ENTRANCE_GESTURES, type Holiday, HOLIDAY_GESTURES, IDLE_GESTURES, type IdleGesture, SEASONAL_GESTURES, type Season} from "../../assets/zyneon/scripts/skineditor/gestures.ts";
import {ContextMenu, type ContextMenuEntry, ZyneonSettings} from "../../assets/zyneon/scripts";

const props = withDefaults(defineProps<{
  /** The skin to show, `null` for none. */
  source: SkinSource | null
  /** The arm model, the one of the skin if omitted. */
  model?: SkinModel
  /** The pose of the player model, the user can change it with `controls`. */
  pose?: Pose
  /** A cape texture to show. */
  cape?: SkinSource | null
  /** What the player wears on its back, a cape if omitted and `cape` is set. */
  back?: BackAccessory
  /** Shows the buttons for pose, back accessory and arm model. */
  controls?: boolean
}>(), {pose: 'idle', cape: null, controls: true});
const emit = defineEmits<{ (event: 'error', error: unknown): void }>();
const {t} = useI18n();

const container = ref<HTMLDivElement | null>(null);
const state = ref<'empty' | 'loading' | 'ready' | 'error' | 'unsupported'>('empty');
const pose = ref<Pose>(props.pose);
const model = ref<SkinModel>(props.model ?? 'classic');
const poses: { id: Pose, icon: string }[] = [
  {id: 'stand', icon: 'bi bi-person-standing'},
  {id: 'idle', icon: 'icon-wind'},
  {id: 'walk', icon: 'icon-footprints'}
];
const models: SkinModel[] = ['classic', 'slim'];
const back = ref<BackAccessory>(props.back ?? (props.cape ? 'cape' : 'none'));
const backs: { id: BackAccessory, icon: string }[] = [
  {id: 'cape', icon: 'icon-flag'},
  {id: 'elytra', icon: 'icon-feather'}
];
let capeImage: TextureImage | null = null;
let capeRequest = 0;
let renderer: SkinRenderer3D | null = null;
let preview: SkinPreview | null = null;
let request = 0;
/** Whether the player already came into the view, the entrance only plays for the first skin. */
let entered = false;

const load = async () => {
  const current = ++request;
  if (!renderer) return;
  if (!props.source) {
    state.value = 'empty';
    return;
  }
  state.value = 'loading';
  try {
    const loaded = await loadSkinPreview(props.source, props.model);
    if (current !== request || !renderer) return;
    preview = loaded;
    model.value = loaded.model;
    renderer.setLayout(loaded.layout);
    renderer.updateTexture(loaded.composite);
    if (!entered) {
      entered = true;
      renderer.playEntrance();
    }
    activity();
    state.value = 'ready';
  } catch (error) {
    if (current !== request) return;
    state.value = 'error';
    emit('error', error);
  }
};

const applyBack = () => renderer?.setBackAccessory(back.value, capeImage);

const hasCape = ref(false);

const loadCape = async () => {
  const current = ++capeRequest;
  if (!props.cape) {
    capeImage = null;
    hasCape.value = false;
    back.value = 'none';
    applyBack();
    return;
  }
  try {
    const image = await loadCapeImage(props.cape);
    if (current !== capeRequest) return;
    capeImage = image;
    hasCape.value = true;
    if (back.value === 'none') back.value = 'cape';
    applyBack();
  } catch (error) {
    if (current !== capeRequest) return;
    capeImage = null;
    hasCape.value = false;
    back.value = 'none';
    applyBack();
    emit('error', error);
  }
};

onMounted(() => {
  if (!container.value) return;
  if (!SkinRenderer3D.isSupported()) {
    state.value = 'unsupported';
    return;
  }
  try {
    renderer = new SkinRenderer3D(container.value, {powerPreference: skinEditorSettings.gpuPreference, antialias: skinEditorSettings.antialias, maxPixelRatio: skinEditorSettings.renderScale});
  } catch (error) {
    getLogger('SkinViewer').error('WebGL initialisation failed', error);
    state.value = 'unsupported';
    return;
  }
  renderer.setShading(true);
  renderer.setTurntable(true);
  renderer.setIdleGestures(true);
  renderer.setPose(pose.value);
  applyBack();
  void load();
  void loadCape();
});

/** How long the player waits without any interaction before it goes to bed, in milliseconds. */
const SLEEP_AFTER = 5 * 60 * 1000;

const sleeping = ref(false);
let sleepTimer: number | null = null;

/**
 * Sends the player to bed.
 */
const fallAsleep = () => {
  sleepTimer = null;
  if (!renderer || state.value !== 'ready') return;
  renderer.setSleeping(true);
  sleeping.value = true;
};

/**
 * Counts as interaction: wakes the player up and starts the time until it sleeps again.
 *
 * @returns `true` if the player was asleep
 */
const activity = (): boolean => {
  const wasSleeping = sleeping.value;
  if (wasSleeping) {
    renderer?.setSleeping(false);
    sleeping.value = false;
  }
  if (sleepTimer !== null) clearTimeout(sleepTimer);
  sleepTimer = window.setTimeout(fallAsleep, SLEEP_AFTER);
  return wasSleeping;
};

let press: { x: number, y: number, time: number } | null = null;

const onPointerDown = (event: PointerEvent) => {
  press = {x: event.clientX, y: event.clientY, time: performance.now()};
  if (!sleeping.value) activity();
};

const onPointerUp = (event: PointerEvent) => {
  const start = press;
  if (event.button !== 0 || !start || !renderer || state.value !== 'ready') return;
  const moved = Math.hypot(event.clientX - start.x, event.clientY - start.y);
  if (moved > 5 || performance.now() - start.time > 400) return;
  if (activity()) return;
  if (renderer.pickPart(event.clientX, event.clientY)) renderer.react();
};

/** The seasons in the development menu with their icons. */
const SEASONS: { id: Season, icon: string }[] = [
  {id: 'winter', icon: 'icon-snowflake'},
  {id: 'spring', icon: 'icon-flower'},
  {id: 'summer', icon: 'icon-sun'},
  {id: 'autumn', icon: 'icon-leaf'}
];

/** The holidays in the development menu with their icons. */
const HOLIDAYS: { id: Holiday, icon: string }[] = [
  {id: 'nicholas', icon: 'icon-candy'},
  {id: 'christmas', icon: 'icon-tree-pine'},
  {id: 'newYear', icon: 'icon-sparkles'},
  {id: 'valentine', icon: 'icon-heart'},
  {id: 'easter', icon: 'icon-egg'},
  {id: 'halloween', icon: 'icon-ghost'}
];

/**
 * @returns a submenu that plays each of the gestures
 */
const gestureMenu = (labelKey: string, icon: string, gestures: IdleGesture[]): ContextMenuEntry => ({
  labelKey,
  icon,
  children: gestures.map(gesture => ({
    id: gesture.id,
    label: gesture.id,
    action: () => renderer?.playGesture(gesture)
  }))
});

const onContextMenu = (event: MouseEvent) => {
  const start = press;
  if (!ZyneonSettings.isDev || !renderer || state.value !== 'ready') return;
  if (start && Math.hypot(event.clientX - start.x, event.clientY - start.y) > 5) return;
  if (!renderer.pickPart(event.clientX, event.clientY)) return;
  event.preventDefault();
  ContextMenu.openAt(event.clientX, event.clientY, [
    {headingKey: 'contextMenu.animations'},
    gestureMenu('contextMenu.entrances', 'icon-log-in', ENTRANCE_GESTURES),
    gestureMenu('contextMenu.gestures', 'icon-hand', IDLE_GESTURES),
    gestureMenu('contextMenu.reactions', 'icon-zap', CLICK_REACTIONS),
    {
      labelKey: 'contextMenu.seasonal',
      icon: 'icon-calendar-heart',
      children: SEASONS.map(season => gestureMenu('contextMenu.seasons.' + season.id, season.icon, SEASONAL_GESTURES.filter(gesture => gesture.season === season.id)))
    },
    {
      labelKey: 'contextMenu.holiday',
      icon: 'icon-party-popper',
      children: HOLIDAYS.map(holiday => gestureMenu('contextMenu.holidays.' + holiday.id, holiday.icon, HOLIDAY_GESTURES.filter(gesture => gesture.holiday === holiday.id)))
    },
    {separator: true},
    sleeping.value ? {id: 'wakeUp', label: 'wakeUp', icon: 'icon-sun', action: () => void activity()} : {id: 'sleep', label: 'sleep', icon: 'icon-moon', action: fallAsleep}
  ]);
};

onBeforeUnmount(() => {
  if (sleepTimer !== null) clearTimeout(sleepTimer);
  request++;
  renderer?.dispose();
  renderer = null;
});

watch(() => [props.source, props.model], () => void load());
watch(() => [props.source, props.model, props.cape, props.pose, props.back, pose.value, back.value, model.value], () => void activity());
watch(() => props.pose, value => pose.value = value);
watch(() => props.back, value => {
  if (value) back.value = value;
});
watch(() => props.cape, () => void loadCape());
watch(back, applyBack);
watch(pose, value => renderer?.setPose(value));
watch(model, value => {
  if (!renderer || !preview) return;
  renderer.setLayout(getLayout(preview.format, value, preview.layout.scale));
  renderer.updateTexture(preview.composite);
});
</script>

<template>
  <div class="skin-viewer" :class="state">
    <div v-if="controls && state === 'ready'" class="skin-viewer-top">
      <div v-if="hasCape" class="zyn-segmented small">
        <button v-for="entry in backs" :key="entry.id" :class="{'active': back === entry.id}" v-tooltip="t('pages.skins.viewer.back.' + entry.id)" @click="back = entry.id"><i :class="entry.icon"></i></button>
      </div>
      <div class="zyn-segmented small skin-viewer-poses">
        <button v-for="entry in poses" :key="entry.id" :class="{'active': pose === entry.id}" v-tooltip="t('pages.skins.viewer.pose.' + entry.id)" @click="pose = entry.id"><i :class="entry.icon"></i></button>
      </div>
    </div>
    <div class="skin-viewer-stage">
      <div ref="container" class="skin-viewer-canvas" @pointerdown="onPointerDown" @pointerup="onPointerUp" @contextmenu.capture="onContextMenu"></div>
      <div v-if="sleeping" class="skin-viewer-sleep" aria-hidden="true"><span>z</span><span>z</span><span>Z</span></div>
      <i v-if="state === 'loading'" class="icon-loader-circle skin-viewer-status animate-spin"></i>
      <i v-else-if="state === 'error' || state === 'unsupported'" class="icon-image-off skin-viewer-status"></i>
    </div>
    <div v-if="controls && state === 'ready'" class="zyn-segmented small skin-viewer-models">
      <button v-for="entry in models" :key="entry" :class="{'active': model === entry}" @click="model = entry">{{ t('pages.skins.viewer.model.' + entry) }}</button>
    </div>
  </div>
</template>

<style scoped>
.skin-viewer {
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
  width: 100%;
  min-width: 0;
  min-height: 0;
  cursor: grab;

  &:active {
    cursor: grabbing;
  }

  &.empty, &.error, &.unsupported {
    cursor: default;
  }
}

.skin-viewer-stage {
  position: relative;
  flex: 1 1 0;
  min-height: 0;
}

.skin-viewer-sleep {
  position: absolute;
  left: 30%;
  top: 34%;
  pointer-events: none;
  font-weight: 700;
  color: var(--zyn-foreground-alt);
}

.skin-viewer-sleep span {
  position: absolute;
  opacity: 0;
  animation: skin-viewer-snore 3s ease-out infinite;
  animation-delay: 2.6s;
}

.skin-viewer-sleep span:nth-child(2) {
  animation-delay: 3.6s;
  font-size: 1.15em;
}

.skin-viewer-sleep span:nth-child(3) {
  animation-delay: 4.6s;
  font-size: 1.35em;
}

@keyframes skin-viewer-snore {
  0% {
    opacity: 0;
    transform: translate(0, 0) rotate(-10deg);
  }
  20% {
    opacity: 0.9;
  }
  100% {
    opacity: 0;
    transform: translate(1.2rem, -2.2rem) rotate(10deg);
  }
}

.skin-viewer.empty .skin-viewer-canvas, .skin-viewer.error .skin-viewer-canvas {
  visibility: hidden;
}

.skin-viewer-canvas {
  position: absolute;
  inset: 0;
  overflow: hidden;
  touch-action: none;
}

.skin-viewer-top {
  display: flex;
  justify-content: space-between;
  gap: 0.35rem;
  margin: 0.5rem 0.5rem 0.25rem;
  cursor: default;
}

.skin-viewer-poses {
  margin-left: auto;
}

.skin-viewer-models {
  margin: 0 0.5rem 0.5rem;
  cursor: default;

  button {
    flex: 1 1 0;
  }
}


.skin-viewer-status {
  position: absolute;
  inset: 0;
  margin: auto;
  width: fit-content;
  height: fit-content;
  font-size: 1.5rem;
  opacity: 0.5;
  pointer-events: none;
}
</style>
