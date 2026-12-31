<script setup lang="ts">
import {getLogger} from "../../assets/zyneon/scripts";
import {onBeforeUnmount, onDeactivated, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import type {BackAccessory, Pose, SkinModel, SkinPreview, SkinSource} from "../../assets/zyneon/scripts/skineditor";
import {getLayout, loadCapeImage, loadSkinPreview} from "../../assets/zyneon/scripts/skineditor";
import {SkinRenderer3D, type TextureImage} from "../../assets/zyneon/scripts/skineditor/renderer3d.ts";
import {skinEditorSettings} from "../../assets/zyneon/scripts/skineditor/settings.ts";
import {CLICK_REACTIONS, ENTRANCE_GESTURES, GRAB_REACTIONS, type Holiday, HOLIDAY_GESTURES, IDLE_GESTURES, type IdleGesture, SEASONAL_GESTURES, type Season, SPIN_FALLS} from "../../assets/zyneon/scripts/skineditor/gestures.ts";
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
  /** Where the buttons for pose and back accessory go instead of above the model, for example into a header. */
  controlsTo?: HTMLElement | null
}>(), {pose: undefined, cape: null, controls: true, controlsTo: null});
const emit = defineEmits<{
  (event: 'error', error: unknown): void
  /** The user chose an arm model with the buttons, the page can keep it in `model`. */
  (event: 'update:model', model: SkinModel): void
}>();
const {t} = useI18n();

const container = ref<HTMLDivElement | null>(null);
const state = ref<'empty' | 'loading' | 'ready' | 'error' | 'unsupported'>('empty');
const pose = ref<Pose>(props.pose ?? skinEditorSettings.libraryPose);
const model = ref<SkinModel>(props.model ?? 'classic');
const poses: { id: Pose, icon: string }[] = [
  {id: 'stand', icon: 'icon-person'},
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

/** Where the library remembers that the player stormed off and has not been called back yet. */
const AWAY_KEY = 'nex.skinLibrary.playerAway';

/**
 * @returns `true` if the player stormed off last time and was not called back through its door
 */
const wasAway = (): boolean => {
  try {
    return localStorage.getItem(AWAY_KEY) === 'true';
  } catch {
    return false;
  }
};

/**
 * Remembers whether the player is away, so it is still away the next time the library opens.
 */
const rememberAway = (away: boolean) => {
  try {
    if (away) {
      localStorage.setItem(AWAY_KEY, 'true');
    } else {
      localStorage.removeItem(AWAY_KEY);
    }
  } catch {
    getLogger('SkinViewer').debug('Could not remember whether the player is away');
  }
};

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
      if (wasAway()) {
        renderer.enterAway();
      } else {
        renderer.playEntrance();
      }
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
  renderer.setIdleGestures(skinEditorSettings.libraryGestures);
  renderer.setAwayListener(rememberAway);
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
  if (renderer.away) {
    sleepTimer = window.setTimeout(fallAsleep, SLEEP_AFTER);
    return;
  }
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

/** Set while the pointer is above the door the player left through, the door can be clicked then. */
const doorHover = ref(false);

const onPointerMove = (event: PointerEvent) => {
  doorHover.value = !!renderer && renderer.away && renderer.pickDoor(event.clientX, event.clientY);
};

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
  if (renderer.away) {
    if (renderer.pickDoor(event.clientX, event.clientY)) {
      renderer.comeBack();
      doorHover.value = false;
    }
    return;
  }
  if (!renderer.pickPart(event.clientX, event.clientY)) return;
  const now = performance.now();
  clicks = clicks.filter(time => now - time < CLICK_SPAM_TIME);
  clicks.push(now);
  if (clicks.length >= CLICK_SPAM_COUNT && Math.random() < CLICK_SPAM_CHANCE) {
    clicks = [];
    renderer.react();
    renderer.leaveAngrily(true);
    return;
  }
  if (event.pointerType === 'mouse' && Math.random() < GRAB_CHANCE) {
    startGrab(event.clientX, event.clientY);
  } else {
    renderer.react();
  }
};

/** How likely a click on the player makes it grab the mouse pointer instead of flinching. */
const GRAB_CHANCE = 0.08;
/** The time in which clicks on the player count as too many, in milliseconds. */
const CLICK_SPAM_TIME = 4000;
/** How many clicks on the player within {@link CLICK_SPAM_TIME} are too many. */
const CLICK_SPAM_COUNT = 6;
/** How likely each further click makes the player storm off when it was clicked too often. */
const CLICK_SPAM_CHANCE = 0.3;
/** How likely the player storms off after it lost the fight for the pointer and fell down. */
const ESCAPE_LEAVE_CHANCE = 0.01;
/** When the player was clicked lately, in milliseconds. */
let clicks: number[] = [];
/** How far the pointer has to be pulled, in screen pixels, until it slips out of the hands. */
const GRAB_ESCAPE = 280;
/** How much of the mouse movement gets through the player's grip, less the further the pointer is pulled out. */
const GRAB_GRIP = 0.6;
/** How far the pointer is thrown at least, in page pixels, where the window allows it. */
const GRAB_MIN_THROW = 220;
/** How hard the player pulls the pointer back to its hands, a spring constant. */
const GRAB_STIFFNESS = 45;
/** How much the pull back is slowed down, so the pointer doesn't bounce. */
const GRAB_DAMPING = 14;
/** How strong the sudden jerks of the player are. */
const GRAB_JERK = 9;
/** How long the player waves the pointer around while the user pulls before throwing it away, in seconds. */
const GRAB_WAVE = 2.8;
/** How long the throw takes, in seconds: swinging back and letting go. */
const GRAB_THROW = 1.1;
/** How far from the edge of the window a thrown pointer lands, in pixels. */
const GRAB_EDGE = 36;

/** The pointer the player holds on to: where it was grabbed, how far it is pulled and the running animation. */
interface GrabState {
  anchorX: number;
  anchorY: number;
  pullX: number;
  pullY: number;
  start: number;
  last: number;
  frame: number;
  locked: boolean;
  /** Struggling with the user while waving the pointer around, or throwing it away. */
  phase: 'struggle' | 'throw';
  /** When the current phase started, in milliseconds. */
  phaseStart: number;
  /** The side the pointer is thrown to: -1 left, 1 right, the player winds up on the other side. */
  side: number;
  /** Where the thrown pointer lands, in page pixels, picked at random when the throw starts. */
  land: { x: number, y: number } | null;
  /** Where the real pointer was on the page while it was still free, matches `origin`. */
  client: { x: number, y: number };
  /** How fast the pointer moves back towards the hands, in pixels per second. */
  velX: number;
  velY: number;
  /** Where the arms point after letting go of a thrown pointer, in screen pixels. */
  follow: { x: number, y: number } | null;
  /** Where the real pointer was when it was grabbed, from the app, `null` where the app can't move it. */
  origin: { x: number, y: number, physical: boolean } | null;
  /** The page position that belongs to `origin`. */
  originClient: { x: number, y: number };
}

const grabCursor = ref<{ x: number, y: number, angle: number } | null>(null);

declare global {
  interface Window {
    pointerPosition?: () => Promise<{ x: number, y: number, physical: boolean } | null>;
    movePointer?: (x: number, y: number) => Promise<unknown>;
  }
}
let grab: GrabState | null = null;

/**
 * Lets the player grab the mouse pointer: the real pointer is locked and hidden, a drawn pointer takes its place and
 * the user has to pull it out of the hands.
 */
const startGrab = (clientX: number, clientY: number) => {
  if (!renderer || grab || !container.value || renderer.away) return;
  const now = performance.now();
  grab = {anchorX: clientX, anchorY: clientY, pullX: 0, pullY: 0, start: now, last: now, frame: 0, locked: false, phase: 'struggle', phaseStart: now, side: Math.random() < 0.5 ? -1 : 1, land: null, client: {x: clientX, y: clientY}, originClient: {x: clientX, y: clientY}, velX: 0, velY: 0, follow: null, origin: null};
  const started = grab;
  const element = container.value;
  const lock = () => {
    if (grab !== started) return;
    try {
      const request = element.requestPointerLock() as unknown as Promise<void> | undefined;
      request?.catch?.(() => undefined);
    } catch {
      getLogger('SkinViewer').debug('Pointer lock is not available, the pointer is only hidden above the viewer');
    }
  };
  if (window.pointerPosition) {
    window.pointerPosition().then(position => {
      if (grab !== started || !position) return;
      started.origin = position;
      started.originClient = {x: started.client.x, y: started.client.y};
    }).catch(() => undefined).finally(lock);
  } else {
    lock();
  }
  document.addEventListener('mousemove', onGrabMove);
  document.addEventListener('pointerlockchange', onLockChange);
  window.addEventListener('keydown', onGrabKey);
  grab.frame = requestAnimationFrame(grabTick);
};

const onGrabMove = (event: MouseEvent) => {
  if (!grab) return;
  if (!grab.locked) {
    grab.client = {x: event.clientX, y: event.clientY};
  }
  if (grab.phase === 'throw') return;
  const urgency = Math.min(1, (performance.now() - grab.phaseStart) / 1000 / GRAB_WAVE);
  const grip = GRAB_GRIP * (1 - 0.45 * Math.min(1, Math.hypot(grab.pullX, grab.pullY) / GRAB_ESCAPE)) * (1 - 0.5 * urgency);
  grab.pullX += event.movementX * grip;
  grab.pullY += event.movementY * grip;
};

const onLockChange = () => {
  if (!grab) return;
  if (document.pointerLockElement === container.value) {
    grab.locked = true;
  } else if (grab.locked) {
    endGrab('kept');
  }
};

const onGrabKey = (event: KeyboardEvent) => {
  if (event.key === 'Escape') endGrab('kept');
};

/**
 * Moves the drawn pointer. While the user pulls, the player pulls back and jerks; when the user stops pulling, the
 * player waves the pointer around for a while and then throws it out of the view.
 */
const grabTick = (now: number) => {
  const state = grab;
  if (!state || !renderer) return;
  const seconds = Math.min(0.05, (now - state.last) / 1000);
  state.last = now;
  const inPhase = (now - state.phaseStart) / 1000;
  let offsetX: number;
  let offsetY: number;
  let strain: number;
  let angle = 0;
  if (state.phase === 'struggle') {
    const rise = Math.min(1, inPhase / 0.4);
    const restX = (Math.sin(inPhase * 9) * 46 + Math.sin(inPhase * 3.3) * 18) * rise;
    const restY = Math.cos(inPhase * 13) * 14 - 60 * rise;
    const outX = state.pullX - restX;
    const outY = state.pullY - restY;
    const urgency = Math.min(1, inPhase / GRAB_WAVE);
    const stiffness = GRAB_STIFFNESS * (1 + 1.5 * urgency);
    state.velX += (-stiffness * outX - GRAB_DAMPING * state.velX) * seconds;
    state.velY += (-stiffness * outY - GRAB_DAMPING * state.velY) * seconds;
    if (Math.random() < seconds * 3.5 * (1 + urgency)) {
      state.velX -= outX * GRAB_JERK;
      state.velY -= outY * GRAB_JERK;
    }
    state.pullX += state.velX * seconds;
    state.pullY += state.velY * seconds;
    const distance = Math.hypot(state.pullX - restX, state.pullY - restY);
    if (distance > GRAB_ESCAPE) {
      endGrab('escaped');
      return;
    }
    strain = Math.min(1, distance / GRAB_ESCAPE);
    offsetX = state.pullX;
    offsetY = state.pullY;
    angle = Math.sin(inPhase * 9) * 25 * rise * (1 - strain);
    if (inPhase > GRAB_WAVE) {
      state.phase = 'throw';
      state.phaseStart = now;
      state.land = pickLanding(state.anchorX, state.anchorY);
      state.side = state.land.x < state.anchorX ? -1 : 1;
    }
  } else {
    const swing = Math.min(1, inPhase / 0.35);
    const fly = Math.min(1, Math.max(0, (inPhase - 0.35) / (GRAB_THROW - 0.35)));
    const glide = 1 - (1 - fly) * (1 - fly);
    const land = state.land ?? pickLanding(state.anchorX, state.anchorY);
    state.land = land;
    const landX = land.x;
    const landY = land.y;
    const wind = -state.side * 60 * Math.sin(swing * Math.PI / 2) * (1 - fly);
    const heldX = state.pullX * (1 - swing) + wind;
    const heldY = state.pullY * (1 - swing) - 90 * swing;
    offsetX = heldX + (landX - state.anchorX - heldX) * glide;
    offsetY = heldY + (landY - state.anchorY - heldY) * glide - Math.sin(fly * Math.PI) * 160;
    angle = state.side * 720 * glide;
    strain = 0.3 * (1 - fly);
    if (inPhase > GRAB_THROW) {
      endGrab('thrown', landX, landY);
      return;
    }
  }
  const x = state.anchorX + offsetX;
  const y = state.anchorY + offsetY;
  grabCursor.value = {x, y, angle};
  const length = Math.hypot(offsetX, offsetY);
  if (state.phase === 'throw' && !state.follow && (now - state.phaseStart) / 1000 > 0.35 + (GRAB_THROW - 0.35) * 0.25) {
    state.follow = {x, y};
  }
  const aimX = state.follow ? state.follow.x : x;
  const aimY = state.follow ? state.follow.y : y;
  renderer.setGrab({x: aimX, y: aimY, strain, pullX: length > 0 ? offsetX / length : 0, pullY: length > 0 ? offsetY / length : 0});
  state.frame = requestAnimationFrame(grabTick);
};

/**
 * Picks a random spot for the thrown pointer: a random direction from the hands, far enough away and at least
 * `GRAB_EDGE` px inside the window.
 *
 * @param fromX where the hands hold the pointer, in page pixels
 * @param fromY see `fromX`
 * @returns the landing spot in page pixels
 */
const pickLanding = (fromX: number, fromY: number): { x: number, y: number } => {
  const minX = GRAB_EDGE;
  const minY = GRAB_EDGE;
  const maxX = Math.max(minX, window.innerWidth - GRAB_EDGE);
  const maxY = Math.max(minY, window.innerHeight - GRAB_EDGE);
  let best = {x: fromX, y: fromY};
  let bestDistance = -1;
  for (let attempt = 0; attempt < 12; attempt++) {
    const direction = Math.random() * Math.PI * 2;
    const dx = Math.cos(direction);
    const dy = Math.sin(direction);
    const reachX = dx > 0 ? (maxX - fromX) / dx : dx < 0 ? (minX - fromX) / dx : Infinity;
    const reachY = dy > 0 ? (maxY - fromY) / dy : dy < 0 ? (minY - fromY) / dy : Infinity;
    const reach = Math.max(0, Math.min(reachX, reachY));
    const distance = reach * (0.5 + Math.random() * 0.5);
    const spot = {
      x: Math.min(maxX, Math.max(minX, fromX + dx * distance)),
      y: Math.min(maxY, Math.max(minY, fromY + dy * distance))
    };
    if (distance >= GRAB_MIN_THROW) return spot;
    if (distance > bestDistance) {
      best = spot;
      bestDistance = distance;
    }
  }
  return best;
};

/**
 * Moves the real pointer to a spot on the page. The first mouse move afterwards shows where it really ended up, a
 * remaining offset is corrected once.
 *
 * @param state the grab that ended
 * @param landX the spot in page pixels
 * @param landY see `landX`
 */
const placePointer = (state: GrabState, landX: number, landY: number) => {
  const origin = state.origin;
  if (!origin || !window.movePointer) return;
  const ratio = window.devicePixelRatio || 1;
  const scale = origin.physical ? ratio : ratio / Math.max(1, Math.round(ratio));
  const targetX = origin.x + (landX - state.originClient.x) * scale;
  const targetY = origin.y + (landY - state.originClient.y) * scale;
  const move = () => {
    void window.movePointer?.(targetX, targetY);
    const check = (event: MouseEvent) => {
      document.removeEventListener('mousemove', check);
      const missX = landX - event.clientX;
      const missY = landY - event.clientY;
      if (Math.abs(missX) < 2 && Math.abs(missY) < 2) return;
      if (Math.hypot(missX, missY) > 200) return;
      void window.movePointer?.(targetX + missX * scale, targetY + missY * scale);
    };
    document.addEventListener('mousemove', check);
    window.setTimeout(() => document.removeEventListener('mousemove', check), 300);
  };
  if (!document.pointerLockElement) {
    window.setTimeout(move, 40);
    return;
  }
  const released = () => {
    if (document.pointerLockElement) return;
    document.removeEventListener('pointerlockchange', released);
    window.setTimeout(move, 40);
  };
  document.addEventListener('pointerlockchange', released);
};

/**
 * Ends holding the pointer and gives the real pointer back.
 *
 * @param outcome `escaped` if the user pulled it free, `thrown` if the player threw it away, `kept` if the user gave up
 * with Escape, `none` to stop silently
 * @param landX where a thrown pointer landed, in screen pixels of the page, the real pointer is moved there
 * @param landY see `landX`
 */
const endGrab = (outcome: 'escaped' | 'thrown' | 'kept' | 'none', landX?: number, landY?: number) => {
  const state = grab;
  if (!state) return;
  grab = null;
  cancelAnimationFrame(state.frame);
  document.removeEventListener('mousemove', onGrabMove);
  document.removeEventListener('pointerlockchange', onLockChange);
  window.removeEventListener('keydown', onGrabKey);
  if (landX !== undefined && landY !== undefined) placePointer(state, landX, landY);
  if (document.pointerLockElement) document.exitPointerLock();
  grabCursor.value = null;
  renderer?.setGrab(null);
  if (outcome !== 'none') renderer?.playGesture(GRAB_REACTIONS[outcome]);
  if (outcome === 'escaped' && Math.random() < ESCAPE_LEAVE_CHANCE) renderer?.leaveAngrily();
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
    gestureMenu('contextMenu.reactions', 'icon-zap', [...CLICK_REACTIONS, ...SPIN_FALLS]),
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
    {id: 'grabPointer', label: 'grabPointer', icon: 'icon-mouse-pointer-2', action: () => startGrab(event.clientX, event.clientY)},
    {id: 'leaveAngrily', label: 'leaveAngrily', icon: 'icon-door-open', action: () => renderer?.leaveAngrily()},
    {id: 'leaveAngrilyQuick', label: 'leaveAngrilyQuick', icon: 'icon-door-closed', action: () => renderer?.leaveAngrily(true)},
    sleeping.value ? {id: 'wakeUp', label: 'wakeUp', icon: 'icon-sun', action: () => void activity()} : {id: 'sleep', label: 'sleep', icon: 'icon-moon', action: fallAsleep}
  ]);
};

onDeactivated(() => endGrab('none'));

onBeforeUnmount(() => {
  endGrab('none');
  if (sleepTimer !== null) clearTimeout(sleepTimer);
  request++;
  renderer?.dispose();
  renderer = null;
});

watch(() => [props.source, props.model], () => void load());

/**
 * Shows the player with another arm model and tells the page, which can apply the outfit with it.
 *
 * @param value the arm model
 */
const chooseModel = (value: SkinModel) => {
  model.value = value;
  emit('update:model', value);
};
watch(() => [props.source, props.model, props.cape, props.pose, props.back, pose.value, back.value, model.value], () => void activity());
watch(() => props.pose, value => pose.value = value ?? skinEditorSettings.libraryPose);
watch(() => skinEditorSettings.libraryPose, value => {
  if (!props.pose) pose.value = value;
});
watch(() => skinEditorSettings.libraryGestures, value => renderer?.setIdleGestures(value));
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
    <Teleport :to="controlsTo ?? 'body'" :disabled="!controlsTo">
      <div v-if="controls && state === 'ready'" class="skin-viewer-top" :class="{'elsewhere': controlsTo}">
        <div v-if="hasCape" class="zyn-segmented small">
          <button v-for="entry in backs" :key="entry.id" :class="{'active': back === entry.id}" v-tooltip="t('pages.skins.viewer.back.' + entry.id)" @click="back = entry.id"><i :class="entry.icon"></i></button>
        </div>
        <div class="zyn-segmented small skin-viewer-poses">
          <button v-for="entry in poses" :key="entry.id" :class="{'active': pose === entry.id}" v-tooltip="t('pages.skins.viewer.pose.' + entry.id)" @click="pose = entry.id"><i :class="entry.icon"></i></button>
        </div>
      </div>
    </Teleport>
    <div class="skin-viewer-stage" :class="{'grabbing': grabCursor}">
      <Teleport to="body">
        <svg v-if="grabCursor" class="skin-viewer-cursor" :style="{left: grabCursor.x + 'px', top: grabCursor.y + 'px', transform: 'rotate(' + grabCursor.angle + 'deg)'}" viewBox="0 0 20 24" aria-hidden="true">
          <path d="M2 2 L2 19.5 L6.6 15.2 L9.8 22 L12.9 20.6 L9.8 14 L16 14 Z"/>
        </svg>
      </Teleport>
      <div ref="container" class="skin-viewer-canvas" @pointerdown="onPointerDown" @pointerup="onPointerUp" @pointermove="onPointerMove" :class="{'door': doorHover}" @contextmenu.capture="onContextMenu"></div>
      <i v-if="state === 'loading'" class="icon-loader-circle skin-viewer-status animate-spin"></i>
      <i v-else-if="state === 'error' || state === 'unsupported'" class="icon-image-off skin-viewer-status"></i>
    </div>
    <div v-if="controls && state === 'ready'" class="zyn-segmented small skin-viewer-models">
      <button v-for="entry in models" :key="entry" :class="{'active': model === entry}" @click="chooseModel(entry)">{{ t('pages.skins.viewer.model.' + entry) }}</button>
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

.skin-viewer-stage.grabbing, .skin-viewer-stage.grabbing * {
  cursor: none;
}

.skin-viewer-cursor {
  position: fixed;
  z-index: 2147483647;
  width: 18px;
  height: 22px;
  margin: -2px 0 0 -2px;
  transform-origin: 2px 2px;
  pointer-events: none;
  fill: #ffffff;
  stroke: #000000;
  stroke-width: 1.2;
  stroke-linejoin: round;
  filter: drop-shadow(0 1px 1px rgba(0, 0, 0, 0.4));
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

.skin-viewer-canvas.door {
  cursor: pointer;
}

.skin-viewer-top {
  display: flex;
  justify-content: space-between;
  gap: 0.35rem;
  margin: 0.5rem 0.5rem 0.25rem;
  cursor: default;
}

.skin-viewer-top.elsewhere {
  margin: 0;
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
