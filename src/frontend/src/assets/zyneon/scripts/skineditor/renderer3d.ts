import {
    BoxGeometry,
    BufferAttribute,
    BufferGeometry,
    Color,
    DataTexture,
    DoubleSide,
    DynamicDrawUsage,
    FrontSide,
    Group,
    InstancedMesh,
    LineBasicMaterial,
    LineLoop,
    LineSegments,
    Mesh,
    MeshBasicMaterial,
    type MeshBasicMaterialParameters,
    MOUSE,
    NearestFilter,
    OrthographicCamera,
    PerspectiveCamera,
    Plane,
    PlaneGeometry,
    Raycaster,
    RGBAFormat,
    Scene,
    SRGBColorSpace,
    UnsignedByteType,
    Vector2,
    Vector3,
    WebGLRenderer
} from "three";
import {OrbitControls} from "three/examples/jsm/controls/OrbitControls.js";
import {PART_IDS, type LayerTarget, type PartId, type Vec3} from "./types.ts";
import {type BoxDef, buildFaces, inflatedFacePoint, type SkinLayout} from "./layout.ts";
import type {BackAccessory, HiddenPartMode, Pose} from "./editor.ts";
import {type Accessory, CLICK_REACTIONS, type EffectContext, ENTRANCE_GESTURES, GESTURE_PAUSE, GRAB_REACTIONS, HOLIDAY_GESTURES, holidayOf, IDLE_GESTURES, type IdleGesture, SEASONAL_GESTURES, seasonOf, SPIN_FALLS} from "./gestures.ts";
import {ParticleSystem} from "./particles.ts";
import {BED_INSIDE, BED_MODEL, buildProp, DOOR_MODEL, DOOR_WIDTH, loadPropModel, propMaterial, type PropModel} from "./props.ts";
import {getLogger} from "../logger.ts";

/** An RGBA image used as texture, for example a cape. */
export interface TextureImage {
    width: number;
    height: number;
    data: Uint8ClampedArray;
}

/** The texture pixel under the mouse in the 3D view. */
export interface Hit3D {
    x: number;
    y: number;
    part: PartId;
    box: BoxDef;
    faceIndex: number;
}

/** Which parts the 3D view shows and how hidden parts are drawn. */
export interface PartViewState {
    selected: PartId[];
    overlay: Record<PartId, boolean>;
    mode: HiddenPartMode;
}

/** The fixed camera positions of the 3D view. */
export type CameraPreset = 'front' | 'back' | 'left' | 'right' | 'top' | 'iso';

const FACE_SHADE: Record<string, number> = {top: 1, bottom: 0.55, front: 0.86, back: 0.86, right: 0.72, left: 0.72};

const TARGET_Y = 16;
/** How likely a gesture of the current season is picked instead of a normal one, if there are any. */
const SEASONAL_CHANCE = 0.35;
/** How likely a gesture of the current holiday is picked, if there are any. */
const HOLIDAY_CHANCE = 0.5;
/** What the turntable camera fits into the view while the player stands: height, width and the height it looks at. */
const TURNTABLE_FRAME = {height: 36, width: 22, y: TARGET_Y};
/** What the turntable camera fits into the view while the player sleeps in the bed. */
const SLEEP_FRAME = {height: 28, width: 46, y: 9};
/** How high the lying player is lifted, so its back rests on the mattress. */
const BED_LYING_HEIGHT = 11.5;
/** How far the bed slides in from the right edge of the view. */
const BED_TRAVEL = 70;
/** The direction to the left edge of the view from the default turntable camera. */
const SCREEN_LEFT_XZ: [number, number] = [-0.825, -0.565];
/** How long lying down takes, in seconds. */
const SLEEP_ENTER = 2.6;
/** How long getting up takes, in seconds. */
const SLEEP_LEAVE = 1.8;
/** How far the lying player is lifted when a cape or elytra lies pressed flat between its back and the mattress. */
const BACK_PRESSED_LIFT = 0.6;
/** How many seconds lie between two snoring letters. */
const SNORE_EVERY = 1.1;
/** The pixels of the letter that rises from a sleeping player. */
const SNORE_PIXELS = [
    '#####',
    '...#.',
    '..#..',
    '.#...',
    '#####'
];
const TURNTABLE_POLAR = Math.PI / 2 - 0.18;
const TURNTABLE_AZIMUTH = 0.6;
/** How often the player falls over from fast turns before it storms off through a door, picked anew each time. */
const ANGRY_AFTER: [number, number] = [8, 16];
/** How much faster the short way of storming off plays, for example after too many clicks. */
const QUICK_LEAVE = 1.7;
/** How long the door takes to slide in when the player is still away from last time, in seconds. */
const DOOR_ARRIVAL = 1.1;
/** How long storming off takes, from the angry stomping until the door is shut, in seconds. */
const LEAVE_DURATION = 6.3;
/** How long coming back through the door takes, in seconds. */
const RETURN_DURATION = 4.4;
/** When the player stomps while it is angry, in seconds after it started to storm off. */
const STOMPS = [0.55, 1.05, 1.55, 2.05];
/** How long one stomp takes, the foot hits the ground at its end, in seconds. */
const STOMP_TIME = 0.4;
/** How far behind the player the door stands, in model pixels. */
const DOOR_DISTANCE = 11;
/** How far the player walks through the door until it is gone, in model pixels. */
const DOOR_WALK = 17;
/** The shortest and longest pause between two knocks on the door while the player is away, in seconds. */
const KNOCK_PAUSE: [number, number] = [8, 22];
/** When the player knocks on the inside of the door, in seconds after the knocking started. */
const KNOCKS = [0, 0.26, 0.52];
/** How long knocking takes, in seconds. */
const KNOCK_DURATION = 0.9;
/** How much further the camera moves back while the door is there. */
const AWAY_ZOOM = 1.25;
/** The direction from the player away from the camera in the default view, on the ground (x, z). */
const AWAY_DIRECTION: [number, number] = [Math.sin(TURNTABLE_AZIMUTH), -Math.cos(TURNTABLE_AZIMUTH)];
/** The turn of the player that makes it face the door. */
const DOOR_FACING = Math.PI - TURNTABLE_AZIMUTH;
/** The angry mark shown next to the head, one string per row, `#` is a pixel. */
const ANGER_PIXELS = [
    '##.##',
    '#...#',
    '.....',
    '#...#',
    '##.##'
];
/** How far the body lags behind a turn of the view per radian per second of turning. */
const LAG_PER_SPIN = 0.06;
/** The largest lag of the body behind a turn, in radians. */
const LAG_LIMIT = 0.45;
/** How hard the body swings back towards its lag, a spring constant. */
const LAG_STIFFNESS = 90;
/** How quickly the swinging of the body calms down. */
const LAG_DAMPING = 7;
/** How fast the view may turn before the player gets dizzy, in radians per second. */
const SPIN_DIZZY = 12;
/** How much dizziness makes the player fall over: the turning above {@link SPIN_DIZZY}, summed up over time. */
const DIZZY_FALL = 8;
/** How close the pointer has to come to the head for the player to look at it, as part of the view height. */
const LOOK_REACH = 0.45;
/** How far in front of the head the pointer is placed when the player looks at it, in model pixels. */
const LOOK_DEPTH = 14;
/** How far the head turns sideways towards the pointer at most, in radians. */
const LOOK_YAW = 0.4;
/** How far the head tilts up or down towards the pointer at most, in radians. */
const LOOK_PITCH = 0.22;

/**
 * The 3D view of the skin editor and the skin library (three.js): the player model with pose, cape or elytra,
 * shading, hover and picking of texture pixels.
 */
/** How the 3D view creates its WebGL context, these values can't change while it runs. */
export interface Renderer3DOptions {
    /** Which graphics card is asked for. */
    powerPreference?: 'default' | 'high-performance' | 'low-power';
    /** Whether edges are smoothed. */
    antialias?: boolean;
    /** An opaque background colour as `0xRRGGBB`, `null` for a transparent canvas. */
    background?: number | null;
    /** The number of screen pixels per CSS pixel, `0` follows the display up to 2. */
    maxPixelRatio?: number;
    /** Called when the browser took the graphics context away, for example after a driver reset. */
    onContextLost?: () => void;
    /** Called when the browser gave a lost graphics context back. */
    onContextRestored?: () => void;
}

export class SkinRenderer3D {

    readonly canvas: HTMLCanvasElement;
    private readonly renderer: WebGLRenderer;
    private readonly scene = new Scene();
    private readonly camera = new PerspectiveCamera(32, 1, 1, 1000);
    private readonly controls: OrbitControls;
    private readonly raycaster = new Raycaster();
    private readonly model = new Group();
    private readonly hoverLine: LineLoop;
    private readonly resizeObserver: ResizeObserver;
    private readonly visibilityObserver: IntersectionObserver;
    private visible = true;

    private layout: SkinLayout | null = null;
    private texture: DataTexture | null = null;
    private textureData: Uint8Array | null = null;
    private meshes: Mesh[] = [];
    private baseMaterial: MeshBasicMaterial | null = null;
    private overlayMaterial: MeshBasicMaterial | null = null;
    private ghostMaterial: MeshBasicMaterial | null = null;
    private lockedMaterial: MeshBasicMaterial | null = null;
    private lockedOverlayMaterial: MeshBasicMaterial | null = null;
    private partState: PartViewState | null = null;
    private shading = true;
    private readonly parts = {} as Record<PartId, Group>;
    private readonly back = new Group();
    private backMeshes: Mesh[] = [];
    private backTexture: DataTexture | null = null;
    private backMaterial: MeshBasicMaterial | null = null;
    private pose: Pose = 'stand';
    private animationFrame = 0;
    private animationStart = 0;
    private voxel = false;
    private gridBase = false;
    private gridOverlay = false;
    private readonly gridMaterial = new LineBasicMaterial({color: 0x000000, transparent: true, opacity: 0.4, depthWrite: false});
    private voxelBatches: { mesh: InstancedMesh, box: BoxDef, starts: number[] }[] = [];
    private voxelGeometry: BufferGeometry | null = null;
    private readonly voxelMaterial = new MeshBasicMaterial({vertexColors: true});
    private readonly hiddenMaterial = new MeshBasicMaterial({visible: false});
    private lastComposite: Uint8ClampedArray | null = null;
    private renderQueued = false;
    private disposed = false;
    private contextLost = false;
    private idleGestures = false;
    private gesture: IdleGesture | null = null;
    private gestureStart = 0;
    private nextGestureAt = 0;
    private gestureSoon = false;
    private reaction: IdleGesture | null = null;
    private reactionStart = 0;
    private readonly particles = new ParticleSystem();
    private pivots: Record<PartId, Vec3> = {head: [0, 24, 0], body: [0, 12, 0], rightArm: [-6, 22, 0], leftArm: [6, 22, 0], rightLeg: [-2, 12, 0], leftLeg: [2, 12, 0]};
    private readonly gestureRun: EffectRun = {fired: new Set(), last: new Map(), puffs: 0};
    private readonly reactionRun: EffectRun = {fired: new Set(), last: new Map(), puffs: 0};
    private pendingEffects: ((fx: EffectContext) => void)[] = [];
    private readonly accessories = new Map<Accessory, Group>();
    private gestureAccessory: Accessory | null = null;
    private reactionAccessory: Accessory | null = null;
    private readonly effectContext: EffectContext = {
        spawn: options => this.particles.spawn(options),
        point: (part, x, y, z) => {
            const pivot = this.pivots[part];
            const point = this.parts[part].localToWorld(new Vector3(x - pivot[0], y - pivot[1], z - pivot[2]));
            return [point.x, point.y, point.z];
        }
    };
    private sleepState: 'awake' | 'entering' | 'asleep' | 'leaving' = 'awake';
    private sleepStart = 0;
    private bed: Bed | null = null;
    private readonly accessoryMaterial = new MeshBasicMaterial({vertexColors: true});
    /** The textured material of the bed, created when the bed is first needed. */
    private bedMaterial: MeshBasicMaterial | null = null;
    /** The Blockbench model of the bed, `null` until it is loaded. */
    private bedModel: PropModel | null = null;
    /** The Blockbench model of the door, `null` until it is loaded. */
    private doorModel: PropModel | null = null;
    /** Whether the models of the bed and the door are being loaded or were loaded. */
    private propsRequested = false;
    /** Set when the player should be shown as away as soon as the door is loaded. */
    private awayPending = false;
    /** The textured material of the door, created when the door is first needed. */
    private doorMaterial: MeshBasicMaterial | null = null;
    /** The timer for the next knocking on the door while the player is away. */
    private knockTimer: number | null = null;
    /** When the current knocking started, in seconds, `0` while nobody knocks. */
    private knockStart = 0;
    /** How many knocks of the current knocking already made dust. */
    private knockFired = 0;
    private frameHeight = TURNTABLE_FRAME.height;
    private frameWidth = TURNTABLE_FRAME.width;
    private frameY = TARGET_Y;
    private lastTick = 0;
    private grab: CursorGrab | null = null;
    private grabPoint: Vector3 | null = null;
    private grabStrain = 0;
    private lastGrabTime = 0;
    private lastGrabDust = 0;
    /** Whether the player is here, storms off through a door, is gone, or comes back. */
    private awayState: 'here' | 'leaving' | 'away' | 'returning' = 'here';
    /** When the current step of leaving or coming back started, in seconds. */
    private awayStart = 0;
    /** How many of the effects of the current step of leaving or coming back already ran. */
    private awayFired = 0;
    /** How often the player fell over from fast turns since it last stormed off. */
    private fallCount = 0;
    /** Set when the player fell over too often, it storms off once the fall is over. */
    private leaveSoon = false;
    /** Whether the player storms off the short way, see {@link QUICK_LEAVE}. */
    private leaveQuick = false;
    /** How often the player has to fall over until it storms off, see {@link ANGRY_AFTER}. */
    private angryAfter = randomBetween(ANGRY_AFTER);
    /** When the door started to slide in for a player that is still away from last time, in seconds, else `0`. */
    private doorArrival = 0;
    /** Told when the player storms off (`true`) or is called back (`false`), so the page can remember it. */
    private awayListener: ((away: boolean) => void) | null = null;
    /** The door the player leaves through, built when it is first needed. */
    private door: Door | null = null;
    /** Keeps only what is in front of the door while the player walks through it. */
    private readonly doorClip = new Plane();
    /** Whether {@link doorClip} is in use. */
    private doorClipping = false;
    /** The effects while the player storms off, by time in seconds. */
    private readonly leaveEvents: AwayEvent[] = [
        {at: 0.45, run: (fx: EffectContext) => this.angerMark(fx)},
        ...[0.35, 0.7, 1.05, 1.4, 1.75, 2.1, 2.45].map(at => ({at, run: (fx: EffectContext) => this.steam(fx)})),
        ...STOMPS.map((at, index) => ({at: at + STOMP_TIME, run: (fx: EffectContext) => this.stompDust(fx, index % 2 === 0 ? 'rightLeg' : 'leftLeg')})),
        {at: 5.85, run: (fx: EffectContext) => this.doorDust(fx)}
    ].sort((a, b) => a.at - b.at);
    /** The effects while the player comes back, by time in seconds. */
    private readonly returnEvents: AwayEvent[] = [
        {at: 2.15, run: fx => this.doorDust(fx)}
    ];
    /** Set while a frame of the animation loop runs, so nothing inside it starts a second loop. */
    private ticking = false;
    /** Set when the camera moved since the last frame, so the player can react to it. */
    private cameraMoved = false;
    /** Set when the pointer moved near the view since the last frame. */
    private pointerMoved = false;
    /** Whether the player still moves after the camera or the pointer moved: swinging out or turning the head. */
    private motionSettling = false;
    /** When the reactions to the camera and the pointer were last updated, in seconds. */
    private lastMotionTime = 0;
    /** The angle of the camera around the player in the last frame, `null` before the first one. */
    private lastAzimuth: number | null = null;
    /** How fast the camera turns around the player, smoothed, in radians per second. */
    private spin = 0;
    /** How far the body lags behind the turn, as an angle around the vertical axis. */
    private lag = 0;
    /** How fast {@link lag} changes. */
    private lagVelocity = 0;
    /** How dizzy the player is from fast turns, it falls over above {@link DIZZY_FALL}. */
    private dizziness = 0;
    /** Where the mouse pointer is on the page, `null` when it left the window. */
    private pointerClient: { x: number, y: number } | null = null;
    /** How far the head is turned towards the pointer: `x` sideways, `y` up and down. */
    private readonly headLook = new Vector2();
    /** Remembers where the pointer is, so the player can look at it. */
    private readonly onPointerMove = (event: PointerEvent) => {
        this.pointerClient = {x: event.clientX, y: event.clientY};
        if (!this.idleGestures) return;
        this.pointerMoved = true;
        this.startAnimation();
    };
    /** Forgets the pointer when it leaves the window. */
    private readonly onPointerLeave = () => {
        this.pointerClient = null;
        if (!this.idleGestures) return;
        this.pointerMoved = true;
        this.startAnimation();
    };
    private gestureZoom = 1;
    private lastSnore = 0;
    private snoreCount = 0;
    private turntable = false;

    constructor(container: HTMLElement, options: Renderer3DOptions = {}) {
        this.canvas = document.createElement('canvas');
        this.canvas.className = 'skin-editor-canvas-3d';
        container.appendChild(this.canvas);
        this.canvas.addEventListener('webglcontextlost', event => {
            event.preventDefault();
            this.contextLost = true;
            options.onContextLost?.();
        });
        this.canvas.addEventListener('webglcontextrestored', () => {
            this.contextLost = false;
            options.onContextRestored?.();
        });

        const opaque = options.background !== undefined && options.background !== null;
        this.renderer = new WebGLRenderer({canvas: this.canvas, antialias: options.antialias ?? true, alpha: !opaque, powerPreference: options.powerPreference ?? 'default'});
        const fixedRatio = options.maxPixelRatio ?? 0;
        this.renderer.setPixelRatio(fixedRatio > 0 ? fixedRatio : Math.min(window.devicePixelRatio || 1, 2));
        this.renderer.setClearColor(opaque ? options.background! : 0x000000, opaque ? 1 : 0);
        this.renderer.outputColorSpace = SRGBColorSpace;

        this.scene.add(this.model);
        this.scene.add(this.particles.group);
        for (const part of PART_IDS) {
            const group = new Group();
            this.parts[part] = group;
            this.model.add(group);
        }
        this.parts.body.add(this.back);

        this.controls = new OrbitControls(this.camera, this.canvas);
        this.controls.target.set(0, TARGET_Y, 0);
        this.controls.enableDamping = false;
        this.controls.minDistance = 25;
        this.controls.maxDistance = 220;
        this.controls.rotateSpeed = 0.9;
        this.controls.zoomSpeed = 1.2;
        this.setLeftMouseNavigation(false);
        this.controls.addEventListener('change', () => {
            this.requestRender();
            if (!this.idleGestures) return;
            this.cameraMoved = true;
            this.startAnimation();
        });
        window.addEventListener('pointermove', this.onPointerMove);
        document.documentElement.addEventListener('pointerleave', this.onPointerLeave);

        const lineGeometry = new BufferGeometry();
        lineGeometry.setAttribute('position', new BufferAttribute(new Float32Array(12), 3));
        this.hoverLine = new LineLoop(lineGeometry, new LineBasicMaterial({color: 0xffffff, transparent: true, opacity: 0.9, depthTest: true}));
        this.hoverLine.visible = false;
        this.hoverLine.renderOrder = 10;
        this.scene.add(this.hoverLine);

        this.setCameraPreset('iso');

        this.resizeObserver = new ResizeObserver(() => this.resize());
        this.resizeObserver.observe(container);
        this.visibilityObserver = new IntersectionObserver(entries => {
            this.visible = entries.some(entry => entry.isIntersecting);
            if (this.visible) this.startAnimation();
        });
        this.visibilityObserver.observe(this.canvas);
        this.resize();
    }

    /**
     * Draws a test picture with a small texture into the canvas and reads one pixel back, to find graphics drivers that
     * show nothing or a white area instead of the model.
     *
     * @returns `true` if the pixel has the expected colour, `false` if not, `null` if the view is too small to test
     */
    probe(): boolean | null {
        if (this.disposed) return null;
        const gl = this.renderer.getContext();
        if (gl.isContextLost()) return false;
        const size = this.renderer.getDrawingBufferSize(new Vector2());
        if (size.x < 4 || size.y < 4) return null;
        const expected = [40, 160, 90];
        const texture = new DataTexture(new Uint8Array([...expected, 255]), 1, 1, RGBAFormat, UnsignedByteType);
        texture.colorSpace = SRGBColorSpace;
        texture.needsUpdate = true;
        const material = new MeshBasicMaterial({map: texture});
        const geometry = new PlaneGeometry(2, 2);
        const scene = new Scene();
        scene.add(new Mesh(geometry, material));
        const camera = new OrthographicCamera(-1, 1, 1, -1, 0, 2);
        camera.position.z = 1;
        const pixel = new Uint8Array(4);
        try {
            this.renderer.render(scene, camera);
            gl.readPixels(Math.floor(size.x / 2), Math.floor(size.y / 2), 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, pixel);
        } catch {
            return false;
        } finally {
            geometry.dispose();
            material.dispose();
            texture.dispose();
            this.requestRender();
        }
        return expected.every((value, channel) => Math.abs(pixel[channel]! - value) <= 16);
    }

    static isSupported(): boolean {
        try {
            const canvas = document.createElement('canvas');
            return !!(canvas.getContext('webgl2') || canvas.getContext('webgl'));
        } catch {
            return false;
        }
    }

    setLeftMouseNavigation(navigate: boolean) {
        this.controls.mouseButtons = {
            LEFT: navigate ? MOUSE.ROTATE : null,
            MIDDLE: MOUSE.PAN,
            RIGHT: MOUSE.ROTATE
        };
    }

    setCameraPreset(preset: CameraPreset) {
        const distance = 78;
        const positions: Record<CameraPreset, [number, number, number]> = {
            front: [0, TARGET_Y, distance],
            back: [0, TARGET_Y, -distance],
            left: [distance, TARGET_Y, 0],
            right: [-distance, TARGET_Y, 0],
            top: [0, TARGET_Y + distance, 0.01],
            iso: [distance * 0.55, TARGET_Y + distance * 0.3, distance * 0.78]
        };
        const [x, y, z] = positions[preset];
        this.camera.position.set(x, y, z);
        this.controls.target.set(0, TARGET_Y, 0);
        this.controls.update();
        this.requestRender();
    }

    /**
     * Places the camera freely, for decorative views that the user doesn't move.
     *
     * @param azimuth the angle around the model, `0` looks at its front, positive values move the camera to its left
     * @param targetY the height in model pixels the camera looks at
     * @param distance the distance from that point
     */
    setFixedView(azimuth: number, targetY: number, distance: number) {
        this.turntable = false;
        this.controls.enabled = false;
        this.camera.position.set(Math.sin(azimuth) * distance, targetY + distance * 0.08, Math.cos(azimuth) * distance);
        this.controls.target.set(0, targetY, 0);
        this.controls.update();
        this.requestRender();
    }

    setTurntable(enabled: boolean) {
        this.turntable = enabled;
        this.controls.enablePan = !enabled;
        this.controls.enableZoom = !enabled;
        this.controls.minPolarAngle = enabled ? TURNTABLE_POLAR : 0;
        this.controls.maxPolarAngle = enabled ? TURNTABLE_POLAR : Math.PI;
        if (enabled) {
            this.controls.mouseButtons = {LEFT: MOUSE.ROTATE, MIDDLE: null, RIGHT: MOUSE.ROTATE};
            this.camera.position.set(-Math.sin(TURNTABLE_AZIMUTH), TARGET_Y, Math.cos(TURNTABLE_AZIMUTH));
            this.controls.target.set(0, TARGET_Y, 0);
            this.fitTurntable();
        } else {
            this.setLeftMouseNavigation(false);
            this.setCameraPreset('iso');
        }
    }

    private fitTurntable() {
        const halfFov = (this.camera.fov * Math.PI / 180) / 2;
        const height = this.frameHeight, width = this.frameWidth;
        const distance = Math.max(height / 2 / Math.tan(halfFov), width / 2 / (Math.tan(halfFov) * this.camera.aspect)) * 1.08;
        const angle = Math.atan2(this.camera.position.x - this.controls.target.x, this.camera.position.z - this.controls.target.z);
        const azimuth = Number.isFinite(angle) ? angle : 0.5;
        this.camera.position.set(Math.sin(azimuth) * Math.sin(TURNTABLE_POLAR) * distance, this.frameY + Math.cos(TURNTABLE_POLAR) * distance, Math.cos(azimuth) * Math.sin(TURNTABLE_POLAR) * distance);
        this.controls.target.set(0, this.frameY, 0);
        this.controls.update();
        this.requestRender();
    }

    /**
     * Moves the turntable camera smoothly towards the framing of the current state: the standing player, or the bed
     * while sleeping.
     *
     * @param seconds the time since the last frame
     * @returns `true` while the camera still moves
     */
    private updateFraming(seconds: number): boolean {
        if (!this.turntable) return false;
        const base = this.sleepState === 'awake' ? TURNTABLE_FRAME : SLEEP_FRAME;
        const zoom = this.gestureZoom;
        const goal = {height: base.height * zoom, width: base.width * zoom, y: base.y};
        const locked = this.viewLocked;
        this.controls.enabled = !locked;
        const turning = locked && this.turnToFront(seconds);
        const done = Math.abs(goal.height - this.frameHeight) < 0.01 && Math.abs(goal.width - this.frameWidth) < 0.01 && Math.abs(goal.y - this.frameY) < 0.01;
        if (done) return turning;
        const k = 1 - Math.exp(-seconds * 3);
        this.frameHeight += (goal.height - this.frameHeight) * k;
        this.frameWidth += (goal.width - this.frameWidth) * k;
        this.frameY += (goal.y - this.frameY) * k;
        this.fitTurntable();
        return true;
    }

    /**
     * @returns `true` while an entrance, a pointer grab or its ending plays: the camera turns back to the default view
     * and the user can't turn it
     */
    private get viewLocked(): boolean {
        const reaction = this.reaction;
        return this.grab !== null || this.awayState !== 'here' || (reaction !== null && (ENTRANCE_GESTURES.includes(reaction) || Object.values(GRAB_REACTIONS).includes(reaction)));
    }

    /**
     * Turns the turntable camera smoothly back to the default angle.
     *
     * @returns `true` while it still turns
     */
    private turnToFront(seconds: number): boolean {
        const target = this.controls.target;
        const dx = this.camera.position.x - target.x;
        const dz = this.camera.position.z - target.z;
        const angle = Math.atan2(dx, dz);
        let difference = -TURNTABLE_AZIMUTH - angle;
        difference = Math.atan2(Math.sin(difference), Math.cos(difference));
        if (Math.abs(difference) < 0.002) return false;
        const next = angle + difference * (1 - Math.exp(-seconds * 5));
        const radius = Math.hypot(dx, dz);
        this.camera.position.set(target.x + Math.sin(next) * radius, this.camera.position.y, target.z + Math.cos(next) * radius);
        this.controls.update();
        this.requestRender();
        return true;
    }

    /**
     * @returns `true` while the player storms off, is gone behind its door or comes back
     */
    get away(): boolean {
        return this.awayState !== 'here';
    }

    /** `true` while the player storms off or comes back, the animation has to keep running. */
    private get awayMoving(): boolean {
        return this.awayState === 'leaving' || this.awayState === 'returning' || this.knockStart > 0 || this.doorArrival > 0;
    }

    /**
     * Waits a random time and then lets the player knock on the inside of the door.
     */
    private scheduleKnock() {
        if (this.knockTimer !== null) clearTimeout(this.knockTimer);
        const pause = KNOCK_PAUSE[0] + Math.random() * (KNOCK_PAUSE[1] - KNOCK_PAUSE[0]);
        this.knockTimer = window.setTimeout(() => {
            this.knockTimer = null;
            if (this.disposed || this.awayState !== 'away') return;
            this.knockStart = performance.now() / 1000;
            this.knockFired = 0;
            this.startAnimation();
        }, pause * 1000);
    }

    /**
     * Shakes the leaf of the door while the player knocks from inside and lets dust trickle down from the frame.
     *
     * @param time the current time in seconds
     * @returns how far the leaf is pushed out towards the camera, in model pixels
     */
    private knock(time: number): number {
        if (this.knockStart <= 0) return 0;
        const seconds = time - this.knockStart;
        if (seconds >= KNOCK_DURATION) {
            this.knockStart = 0;
            this.scheduleKnock();
            return 0;
        }
        let push = 0;
        KNOCKS.forEach((at, index) => {
            const progress = (seconds - at) / 0.12;
            if (progress > 0 && progress < 1) push += Math.sin(progress * Math.PI) * 0.35;
            if (seconds >= at && index >= this.knockFired) {
                this.knockFired = index + 1;
                this.pendingEffects.push(fx => this.knockDust(fx));
            }
        });
        return push;
    }

    /**
     * Lets a little dust trickle down from the top of the door frame, shaken loose by a knock.
     */
    private knockDust(fx: EffectContext) {
        const door = this.door;
        if (!door) return;
        const base = door.group.position;
        for (let i = 0; i < 4; i++) {
            const across = (Math.random() - 0.5) * DOOR_WIDTH;
            const position: Vec3 = [base.x - SCREEN_LEFT_XZ[0] * across - AWAY_DIRECTION[0] * 1.6, 36, base.z - SCREEN_LEFT_XZ[1] * across - AWAY_DIRECTION[1] * 1.6];
            fx.spawn({position, velocity: [0, -1, 0], gravity: 18, drag: 0.6, life: 1.2, size: 0.35, color: 0xb8ab94});
        }
    }

    /**
     * Lets the player get angry, stomp, and leave through a door that slides in. It stays away until the door is
     * clicked, see {@link comeBack}.
     */
    leaveAngrily(quick: boolean = false) {
        if (this.disposed || this.awayState !== 'here' || this.sleepState !== 'awake' || this.grab || !this.doorModel) return;
        this.leaveQuick = quick;
        if (this.reaction) {
            this.leaveSoon = true;
            return;
        }
        this.startLeaving(performance.now() / 1000);
        this.startAnimation();
    }

    /**
     * Shows the player as still away from last time: nobody is there, only its door slides in and waits to be clicked.
     */
    enterAway() {
        if (this.disposed || this.awayState !== 'here') return;
        if (!this.doorModel) {
            this.awayPending = true;
            this.loadProps();
            return;
        }
        this.startLeaving(performance.now() / 1000);
        this.awayState = 'away';
        this.awayFired = 0;
        this.doorArrival = performance.now() / 1000;
        this.scheduleKnock();
        this.startAnimation();
    }

    /**
     * Sets who is told when the player storms off or is called back.
     */
    setAwayListener(listener: ((away: boolean) => void) | null) {
        this.awayListener = listener;
    }

    /**
     * Lets the player come back through its door.
     *
     * @returns `true` if the player was away and comes back now
     */
    comeBack(): boolean {
        if (this.disposed || this.awayState !== 'away') return false;
        this.awayState = 'returning';
        this.awayStart = performance.now() / 1000;
        this.doorArrival = 0;
        this.leaveQuick = false;
        this.awayListener?.(false);
        this.awayFired = 0;
        this.knockStart = 0;
        if (this.knockTimer !== null) {
            clearTimeout(this.knockTimer);
            this.knockTimer = null;
        }
        this.startAnimation();
        return true;
    }

    /**
     * @returns `true` if the door the player left through is at a point of the page
     */
    pickDoor(clientX: number, clientY: number): boolean {
        const door = this.door;
        if (!door || !door.group.visible) return false;
        const rect = this.canvas.getBoundingClientRect();
        if (rect.width < 1 || rect.height < 1) return false;
        const pointer = new Vector2(((clientX - rect.left) / rect.width) * 2 - 1, -((clientY - rect.top) / rect.height) * 2 + 1);
        this.raycaster.setFromCamera(pointer, this.camera);
        return this.raycaster.intersectObject(door.group, true).length > 0;
    }

    /**
     * Starts loading the Blockbench models of the bed and the door, once.
     */
    private loadProps() {
        if (this.propsRequested) return;
        this.propsRequested = true;
        loadPropModel(BED_MODEL).then(model => {
            if (this.disposed) return;
            this.bedModel = model;
        }).catch(error => getLogger('SkinRenderer').error('The bed model could not be loaded', error));
        loadPropModel(DOOR_MODEL).then(model => {
            if (this.disposed) return;
            this.doorModel = model;
            if (this.awayPending) {
                this.awayPending = false;
                this.enterAway();
            }
        }).catch(error => {
            getLogger('SkinRenderer').error('The door model could not be loaded', error);
            if (this.awayPending) {
                this.awayPending = false;
                this.awayListener?.(false);
                this.playEntrance();
            }
        });
    }

    /**
     * Builds the bed from its model the first time it is needed.
     *
     * @returns `false` while the model is not loaded
     */
    private ensureBed(): boolean {
        if (this.bed) return true;
        const model = this.bedModel;
        if (!model) return false;
        this.bedMaterial ??= propMaterial(model.texture, () => this.requestRender());
        const prop = buildProp(model, this.bedMaterial);
        this.bed = {group: prop.root, blanket: prop.groups.get('blanket') ?? new Group()};
        this.bed.group.visible = false;
        this.scene.add(this.bed.group);
        return true;
    }

    /**
     * Builds the door from its model the first time it is needed.
     *
     * @returns `false` while the model is not loaded
     */
    private ensureDoor(): boolean {
        if (this.door) return true;
        const model = this.doorModel;
        if (!model) return false;
        this.doorMaterial ??= propMaterial(model.texture, () => this.requestRender());
        const prop = buildProp(model, this.doorMaterial);
        const leaf = prop.groups.get('leaf') ?? new Group();
        this.door = {group: prop.root, leaf, leafBase: leaf.position.clone()};
        this.door.group.rotation.y = -TURNTABLE_AZIMUTH;
        this.door.group.visible = false;
        this.scene.add(this.door.group);
        return true;
    }

    /**
     * Starts storming off: the door is built if needed and everything else the player does stops.
     *
     * @param time the current time in seconds
     */
    private startLeaving(time: number) {
        this.awayState = 'leaving';
        this.awayStart = time;
        this.awayFired = 0;
        this.fallCount = 0;
        this.angryAfter = randomBetween(ANGRY_AFTER);
        this.leaveSoon = false;
        this.awayListener?.(true);
        this.reaction = null;
        this.gesture = null;
        if (this.ensureDoor()) this.door!.group.visible = true;
    }

    /**
     * Moves the player and the door while the player storms off, is gone or comes back.
     */
    private applyAway() {
        const door = this.door;
        if (this.awayState === 'here' || !door) {
            this.model.visible = true;
            this.setDoorClip(false);
            return;
        }
        const time = performance.now() / 1000;
        let seconds = (time - this.awayStart) * (this.awayState === 'leaving' && this.leaveQuick ? QUICK_LEAVE : 1);
        if (this.awayState === 'leaving' && seconds >= LEAVE_DURATION) {
            this.runAwayEvents(this.leaveEvents, LEAVE_DURATION);
            this.awayState = 'away';
            this.awayStart = time;
            this.awayFired = 0;
            seconds = 0;
            this.scheduleKnock();
        } else if (this.awayState === 'returning' && seconds >= RETURN_DURATION) {
            this.runAwayEvents(this.returnEvents, RETURN_DURATION);
            this.awayState = 'here';
            door.group.visible = false;
            this.model.visible = true;
            this.setDoorClip(false);
            this.nextGestureAt = 0;
            return;
        }
        let doorIn = 1;
        if (this.doorArrival > 0) {
            doorIn = smoothStep((time - this.doorArrival) / DOOR_ARRIVAL);
            if (time - this.doorArrival >= DOOR_ARRIVAL) this.doorArrival = 0;
        }
        let open = 0;
        let walk = 0;
        let yaw = 0;
        let stride = 0;
        let clip = false;
        if (this.awayState === 'leaving') {
            const turn = smoothStep((seconds - 2.8) / 0.8);
            yaw = -TURNTABLE_AZIMUTH * smoothStep(seconds / 0.35) * (1 - turn) + DOOR_FACING * turn;
            this.stomp(seconds);
            doorIn = smoothStep((seconds - 1.6) / 1.1);
            open = smoothStep((seconds - 3.4) / 0.6) * (1 - smoothStep((seconds - 5.5) / 0.35));
            walk = DOOR_WALK * Math.min(1, Math.max(0, (seconds - 3.9) / 1.4));
            stride = smoothStep((seconds - 3.8) / 0.15) * (1 - smoothStep((seconds - 5.15) / 0.2));
            clip = seconds > 3.9;
            this.runAwayEvents(this.leaveEvents, seconds);
        } else if (this.awayState === 'returning') {
            open = smoothStep(seconds / 0.5) * (1 - smoothStep((seconds - 1.8) / 0.35));
            walk = DOOR_WALK * (1 - Math.min(1, Math.max(0, (seconds - 0.35) / 1.3)));
            yaw = -TURNTABLE_AZIMUTH * (1 - smoothStep((seconds - 1.7) / 0.6));
            stride = smoothStep((seconds - 0.3) / 0.15) * (1 - smoothStep((seconds - 1.5) / 0.2));
            doorIn = 1 - smoothStep((seconds - 2.3) / 1);
            clip = seconds < 1.7;
            this.pout(seconds);
            this.runAwayEvents(this.returnEvents, seconds);
        }
        const swing = Math.sin(seconds * 12) * 0.6 * stride;
        this.parts.rightLeg.rotation.x += swing;
        this.parts.leftLeg.rotation.x -= swing;
        this.parts.rightArm.rotation.x -= swing * 0.8;
        this.parts.leftArm.rotation.x += swing * 0.8;
        this.model.rotation.y += yaw;
        this.model.position.x += AWAY_DIRECTION[0] * walk;
        this.model.position.z += AWAY_DIRECTION[1] * walk;
        this.model.visible = this.awayState !== 'away';
        const out = (1 - doorIn) * BED_TRAVEL;
        door.group.position.set(AWAY_DIRECTION[0] * DOOR_DISTANCE - SCREEN_LEFT_XZ[0] * out, 0, AWAY_DIRECTION[1] * DOOR_DISTANCE - SCREEN_LEFT_XZ[1] * out);
        door.leaf.position.x = door.leafBase.x + open * (DOOR_WIDTH + 1.5);
        door.leaf.position.z = door.leafBase.z + this.knock(time);
        this.gestureZoom = Math.max(this.gestureZoom, 1 + (AWAY_ZOOM - 1) * doorIn);
        this.setDoorClip(clip);
    }

    /**
     * Queues the effects of leaving or coming back that are due.
     *
     * @param events the effects of the current step
     * @param seconds the seconds since the step started
     */
    private runAwayEvents(events: AwayEvent[], seconds: number) {
        while (this.awayFired < events.length && events[this.awayFired]!.at <= seconds) {
            this.pendingEffects.push(events[this.awayFired]!.run);
            this.awayFired++;
        }
    }

    /**
     * Lets the angry player glare into the camera, clench its fists and stomp.
     *
     * @param seconds the seconds since the player started to storm off
     */
    private stomp(seconds: number) {
        const angry = smoothStep(seconds / 0.3) * (1 - smoothStep((seconds - 2.6) / 0.3));
        STOMPS.forEach((at, index) => {
            const progress = (seconds - at) / STOMP_TIME;
            if (progress <= 0 || progress >= 1) return;
            const lift = progress < 0.7 ? smoothStep(progress / 0.7) : 1 - ((progress - 0.7) / 0.3) ** 2;
            const leg = index % 2 === 0 ? this.parts.rightLeg : this.parts.leftLeg;
            leg.rotation.x -= 0.95 * lift;
            this.model.position.y += 0.6 * lift;
        });
        const tremble = Math.sin(seconds * 31) * 0.03 * angry;
        this.parts.rightArm.rotation.z -= 0.18 * angry + tremble;
        this.parts.leftArm.rotation.z += 0.18 * angry + tremble;
        this.parts.rightArm.rotation.x += 0.25 * angry;
        this.parts.leftArm.rotation.x += 0.25 * angry;
        this.parts.head.rotation.x += 0.18 * angry;
        this.model.rotation.x += 0.07 * angry;
    }

    /**
     * Lets the player cross its arms and look away, still a bit offended, after it came back.
     *
     * @param seconds the seconds since the player started to come back
     */
    private pout(seconds: number) {
        const grumpy = smoothStep((seconds - 1.7) / 0.4) * (1 - smoothStep((seconds - 3.8) / 0.5));
        this.parts.rightArm.rotation.x -= 1.3 * grumpy;
        this.parts.leftArm.rotation.x -= 1.3 * grumpy;
        this.parts.rightArm.rotation.z += 0.9 * grumpy;
        this.parts.leftArm.rotation.z -= 0.9 * grumpy;
        this.parts.head.rotation.y += 0.45 * grumpy;
        this.parts.head.rotation.x -= 0.12 * grumpy;
    }

    /**
     * Turns the cut behind the door on or off: the player disappears in the dark doorway.
     */
    private setDoorClip(on: boolean) {
        if (on === this.doorClipping) return;
        this.doorClipping = on;
        if (on) {
            const depth = DOOR_DISTANCE + 0.35;
            this.doorClip.setFromNormalAndCoplanarPoint(new Vector3(-AWAY_DIRECTION[0], 0, -AWAY_DIRECTION[1]), new Vector3(AWAY_DIRECTION[0] * depth, 0, AWAY_DIRECTION[1] * depth));
        }
        this.renderer.clippingPlanes = on ? [this.doorClip] : [];
    }

    /**
     * Shows a red angry mark next to the head, turned towards the camera.
     */
    private angerMark(fx: EffectContext) {
        const center = fx.point('head', 5, 34, 2);
        const yaw = Math.atan2(this.camera.position.x - center[0], this.camera.position.z - center[2]);
        const right: Vec3 = [Math.cos(yaw), 0, -Math.sin(yaw)];
        const pixel = 0.5;
        ANGER_PIXELS.forEach((row, y) => {
            [...row].forEach((value, x) => {
                if (value !== '#') return;
                const across = (x - 2) * pixel;
                const up = (2 - y) * pixel;
                fx.spawn({
                    position: center, life: 2, size: pixel, color: 0xe3262b, rotation: [0, yaw, 0], shrink: true,
                    path: age => {
                        const pulse = 1 + Math.sin(age * 14) * 0.12;
                        return [center[0] + right[0] * across * pulse, center[1] + up * pulse, center[2] + right[2] * across * pulse];
                    }
                });
            });
        });
    }

    /**
     * Lets steam puff out on both sides of the head.
     */
    private steam(fx: EffectContext) {
        for (const side of [-1, 1]) {
            const ear = fx.point('head', side * 4.6, 29, 0);
            const out = fx.point('head', side * 9, 29, 0);
            const dx = out[0] - ear[0];
            const dz = out[2] - ear[2];
            for (let i = 0; i < 3; i++) {
                fx.spawn({position: ear, velocity: [dx * (0.8 + Math.random() * 0.5), 5 + Math.random() * 3, dz * (0.8 + Math.random() * 0.5)], gravity: -2, drag: 0.9, life: 0.7, size: 0.6 + Math.random() * 0.3, color: 0xeeeeee, shrink: true});
            }
        }
    }

    /**
     * Kicks up dust under a foot that stomps on the ground.
     */
    private stompDust(fx: EffectContext, leg: 'rightLeg' | 'leftLeg') {
        const foot = fx.point(leg, leg === 'rightLeg' ? -2 : 2, 0.3, 1);
        for (let i = 0; i < 9; i++) {
            const angle = Math.random() * Math.PI * 2;
            fx.spawn({position: foot, velocity: [Math.cos(angle) * 7, 2 + Math.random() * 3, Math.sin(angle) * 7], gravity: 14, drag: 0.92, life: 0.6, size: 0.6, color: 0xb8ab94});
        }
    }

    /**
     * Kicks up dust in front of the door when it is shut.
     */
    private doorDust(fx: EffectContext) {
        const door = this.door;
        if (!door) return;
        const base = door.group.position;
        for (let i = 0; i < 14; i++) {
            const across = (Math.random() - 0.5) * DOOR_WIDTH;
            const position: Vec3 = [base.x - SCREEN_LEFT_XZ[0] * across - AWAY_DIRECTION[0] * 3, 0.4, base.z - SCREEN_LEFT_XZ[1] * across - AWAY_DIRECTION[1] * 3];
            fx.spawn({position, velocity: [-AWAY_DIRECTION[0] * (2 + Math.random() * 4), 1.5 + Math.random() * 2, -AWAY_DIRECTION[1] * (2 + Math.random() * 4)], gravity: 10, drag: 0.9, life: 0.7, size: 0.6, color: 0xb8ab94});
        }
    }

    /**
     * @returns `true` while the player lies in the bed or is on the way there or back
     */
    get sleeping(): boolean {
        return this.sleepState !== 'awake';
    }

    /**
     * Lets a bed slide in and the player lie down and sleep, or wakes the player up and the bed slides out again.
     */
    setSleeping(sleeping: boolean) {
        if (this.disposed || this.awayState !== 'here') return;
        const now = performance.now() / 1000;
        if (sleeping && (this.sleepState === 'awake' || this.sleepState === 'leaving')) {
            if (!this.ensureBed()) return;
            this.sleepState = 'entering';
            this.sleepStart = now;
            this.reaction = null;
            this.gesture = null;
            this.bed!.group.visible = true;
        } else if (!sleeping && (this.sleepState === 'entering' || this.sleepState === 'asleep')) {
            this.sleepState = 'leaving';
            this.sleepStart = now;
        } else {
            return;
        }
        this.startAnimation();
    }

    /**
     * Lets a pixel "Z" rise from the head of the sleeping player, turned towards the camera.
     *
     * @param pixel the size of one pixel of the letter
     */
    private snore(fx: EffectContext, pixel: number) {
        const head = fx.point('head', 0, 30, 0);
        const yaw = Math.atan2(this.camera.position.x - head[0], this.camera.position.z - head[2]);
        const right: Vec3 = [Math.cos(yaw), 0, -Math.sin(yaw)];
        const life = 2.6;
        SNORE_PIXELS.forEach((row, y) => {
            [...row].forEach((value, x) => {
                if (value !== '#') return;
                const across = (x - 2) * pixel, up = (2 - y) * pixel;
                fx.spawn({
                    position: head, life, size: pixel, color: 0xf2f4ff, rotation: [0, yaw, 0],
                    path: age => {
                        const drift = age * 1.6;
                        const sway = Math.sin(age * 2.4) * 0.8;
                        return [head[0] + right[0] * (across + drift + sway), head[1] + 2 + up + age * 3.2, head[2] + right[2] * (across + drift + sway)];
                    }
                });
            });
        });
    }

    private applySleep() {
        if (this.sleepState === 'awake' || !this.bed) return;
        const seconds = performance.now() / 1000 - this.sleepStart;
        let lying: number;
        let bedIn: number;
        let cover: number;
        if (this.sleepState === 'entering') {
            const p = Math.min(1, seconds / SLEEP_ENTER);
            bedIn = smoothStep(p / 0.4);
            lying = smoothStep((p - 0.4) / 0.45);
            cover = smoothStep((p - 0.82) / 0.18);
            this.model.position.y += 5 * Math.sin(Math.min(1, Math.max(0, (p - 0.4) / 0.5)) * Math.PI);
            if (p >= 1) this.sleepState = 'asleep';
        } else if (this.sleepState === 'leaving') {
            const p = Math.min(1, seconds / SLEEP_LEAVE);
            cover = 1 - smoothStep(p / 0.2);
            lying = 1 - smoothStep((p - 0.12) / 0.45);
            bedIn = 1 - smoothStep((p - 0.45) / 0.45);
            this.model.position.y += 5 * Math.sin(Math.min(1, p / 0.5) * Math.PI);
            if (p >= 1) {
                this.sleepState = 'awake';
                this.bed.group.visible = false;
                this.nextGestureAt = 0;
            }
        } else {
            lying = 1;
            bedIn = 1;
            cover = 1;
            const breath = Math.sin(seconds * 1.6);
            this.model.position.y += breath * 0.12;
            this.parts.head.rotation.y += 0.3;
            this.parts.head.rotation.x -= 0.05 + breath * 0.02;
            if (seconds - this.lastSnore >= SNORE_EVERY || seconds < this.lastSnore) {
                this.lastSnore = seconds;
                const size = 0.28 + (this.snoreCount++ % 3) * 0.08;
                this.pendingEffects.push(fx => this.snore(fx, size));
            }
        }
        const pressed = this.backMeshes.length > 0 ? lying : 0;
        this.back.rotation.x *= 1 - pressed;
        this.back.scale.set(1, 1, 1 - 0.75 * pressed);
        this.model.position.y += BACK_PRESSED_LIFT * pressed;
        const loose = 1 - lying;
        for (const part of ['rightArm', 'leftArm', 'rightLeg', 'leftLeg'] as const) {
            const rotation = this.parts[part].rotation;
            rotation.set(rotation.x * loose, rotation.y * loose, rotation.z * loose);
        }
        const out = (1 - bedIn) * BED_TRAVEL;
        this.bed.group.position.set(-SCREEN_LEFT_XZ[0] * out, 0, -SCREEN_LEFT_XZ[1] * out);
        this.bed.blanket.scale.set(0.62 + 0.38 * cover, 0.45 + 0.55 * cover, 1);
        this.model.rotation.order = 'YXZ';
        this.model.rotation.x -= Math.PI / 2 * lying;
        this.model.rotation.y += Math.PI / 2 * lying;
        this.model.position.x += BED_INSIDE / 2 * lying;
        this.model.position.y += BED_LYING_HEIGHT * lying;
    }

    private resize() {
        const parent = this.canvas.parentElement;
        if (!parent || this.disposed) return;
        const width = Math.max(1, parent.clientWidth);
        const height = Math.max(1, parent.clientHeight);
        this.renderer.setSize(width, height, false);
        this.canvas.style.width = width + 'px';
        this.canvas.style.height = height + 'px';
        this.camera.aspect = width / height;
        this.camera.updateProjectionMatrix();
        if (this.turntable) this.fitTurntable();
        this.requestRender();
    }

    setLayout(layout: SkinLayout) {
        if (this.layout === layout) return;
        const sizeChanged = !this.layout || this.layout.width !== layout.width || this.layout.height !== layout.height;
        this.layout = layout;
        if (sizeChanged) this.createTexture(layout.width, layout.height);
        this.buildMeshes();
        this.applyPartState();
    }

    private createTexture(width: number, height: number) {
        this.texture?.dispose();
        this.textureData = new Uint8Array(width * height * 4);
        this.texture = new DataTexture(this.textureData, width, height, RGBAFormat, UnsignedByteType);
        this.texture.magFilter = NearestFilter;
        this.texture.minFilter = NearestFilter;
        this.texture.generateMipmaps = false;
        this.texture.flipY = false;
        this.texture.colorSpace = SRGBColorSpace;
        this.texture.needsUpdate = true;

        for (const material of [this.baseMaterial, this.overlayMaterial, this.ghostMaterial, this.lockedMaterial, this.lockedOverlayMaterial]) material?.dispose();
        this.baseMaterial = faceMaterial({map: this.texture, vertexColors: true, side: FrontSide});
        this.overlayMaterial = faceMaterial({map: this.texture, vertexColors: true, side: DoubleSide, transparent: true, alphaTest: 0.004});
        this.ghostMaterial = faceMaterial({map: this.texture, vertexColors: true, side: FrontSide, transparent: true, opacity: 0.16, depthWrite: false});
        this.lockedMaterial = faceMaterial({map: this.texture, vertexColors: true, side: FrontSide, color: 0x5c5c66});
        this.lockedOverlayMaterial = faceMaterial({map: this.texture, vertexColors: true, side: DoubleSide, transparent: true, alphaTest: 0.004, color: 0x5c5c66});
    }

    private buildMeshes() {
        for (const mesh of this.meshes) {
            mesh.removeFromParent();
            mesh.geometry.dispose();
        }
        this.meshes = [];
        const layout = this.layout;
        if (!layout) return;
        for (const part of PART_IDS) {
            this.pivots[part] = pivotOf(part, layout);
            this.parts[part].position.set(...this.pivots[part]);
        }
        for (const box of layout.boxes) {
            const geometry = buildBoxGeometry(box, layout.width, layout.height, this.shading);
            const mesh = new Mesh(geometry, box.kind === 'overlay' ? this.overlayMaterial! : this.baseMaterial!);
            mesh.userData = {box};
            mesh.renderOrder = box.kind === 'overlay' ? 2 : 1;
            const pivot = pivotOf(box.part, layout);
            mesh.position.set(-pivot[0], -pivot[1], -pivot[2]);
            this.meshes.push(mesh);
            this.parts[box.part].add(mesh);
        }
        this.back.position.set(0, 24 - 12, -2);
        this.rebuildGrids();
        this.applyPose(0);
        if (this.voxel && this.lastComposite) this.buildVoxels(this.lastComposite);
        this.requestRender();
    }

    /**
     * Shows or hides the pixel grid on the inner and the outer layer of the model.
     */
    setGrid(base: boolean, overlay: boolean) {
        if (this.gridBase === base && this.gridOverlay === overlay) {
            return;
        }
        this.gridBase = base;
        this.gridOverlay = overlay;
        this.rebuildGrids();
        this.requestRender();
    }

    private rebuildGrids() {
        for (const mesh of this.meshes) {
            const old = mesh.userData.grid as LineSegments | undefined;
            if (old) {
                old.removeFromParent();
                old.geometry.dispose();
                mesh.userData.grid = undefined;
            }
            const box = mesh.userData.box as BoxDef;
            const wanted = box.kind === 'overlay' ? this.gridOverlay : this.gridBase;
            if (!wanted) {
                continue;
            }
            const grid = new LineSegments(buildGridGeometry(box), this.gridMaterial);
            grid.renderOrder = box.kind === 'overlay' ? 4 : 3;
            mesh.userData.grid = grid;
            mesh.add(grid);
        }
    }

    setPose(pose: Pose) {
        if (this.pose === pose) return;
        this.pose = pose;
        this.gesture = null;
        this.nextGestureAt = 0;
        cancelAnimationFrame(this.animationFrame);
        this.animationFrame = 0;
        if (isAnimated(pose)) {
            this.animationStart = performance.now();
            this.startAnimation();
        } else {
            this.applyPose(0);
            this.requestRender();
            this.startAnimation();
        }
    }

    /**
     * Lets the player make a random gesture every 20 to 40 seconds while the pose is `idle`, for the skin library.
     */
    setIdleGestures(enabled: boolean, soon: boolean = false) {
        if (enabled) this.loadProps();
        this.idleGestures = enabled;
        this.gestureSoon = enabled && soon;
        this.gesture = null;
        this.nextGestureAt = 0;
    }

    /**
     * Lets the player react to a click with a short startled movement, in every pose.
     */
    react() {
        if (this.disposed || this.sleepState !== 'awake' || this.awayState !== 'here') return;
        const choices = CLICK_REACTIONS.filter(reaction => reaction !== this.reaction);
        this.reaction = choices[Math.floor(Math.random() * choices.length)] ?? null;
        this.reactionStart = performance.now() / 1000;
        resetRun(this.reactionRun);
        this.reactionAccessory = null;
        this.startAnimation();
    }

    /**
     * Lets the player come into the view with a random entrance, for example walking in or falling down, in every pose.
     * Call it once the skin is shown.
     */
    playEntrance() {
        if (this.disposed || this.awayState !== 'here') return;
        this.reaction = ENTRANCE_GESTURES[Math.floor(Math.random() * ENTRANCE_GESTURES.length)] ?? null;
        this.reactionStart = performance.now() / 1000;
        resetRun(this.reactionRun);
        this.reactionAccessory = null;
        this.applyPose(isAnimated(this.pose) ? (performance.now() - this.animationStart) / 1000 : 0);
        this.gestureStart = 0;
        this.nextGestureAt = 0;
        this.gestureSoon = false;
        this.startAnimation();
        this.requestRender();
    }

    /**
     * Plays one gesture at once, in every pose, for testing the animations.
     */
    playGesture(gesture: IdleGesture) {
        if (this.disposed || this.awayState !== 'here') return;
        this.reaction = gesture;
        this.reactionStart = performance.now() / 1000;
        resetRun(this.reactionRun);
        this.reactionAccessory = gesture.accessory ?? null;
        this.startAnimation();
        this.requestRender();
    }

    /**
     * Lets the turntable camera move back during gestures that want a wider view.
     */
    private zoomFor(gesture: IdleGesture, progress: number) {
        if (!gesture.zoomOut) return;
        const rise = Math.min(1, Math.max(0, progress / 0.12));
        const fall = Math.min(1, Math.max(0, (1 - progress) / 0.12));
        this.gestureZoom = Math.max(this.gestureZoom, 1 + gesture.zoomOut * Math.min(rise, fall));
    }

    /**
     * Lets the player hold on to the mouse pointer: both hands reach for a point of the screen and the player leans
     * against the pull. `null` lets go.
     */
    setGrab(grab: CursorGrab | null) {
        if (this.disposed) return;
        const starting = !this.grab && grab;
        this.grab = grab;
        if (!grab) {
            this.grabPoint = null;
            this.grabStrain = 0;
        }
        if (starting) {
            this.gesture = null;
            this.startAnimation();
        }
        this.requestRender();
    }

    private applyGrab() {
        const grab = this.grab;
        if (!grab || this.sleepState !== 'awake') return;
        const rect = this.canvas.getBoundingClientRect();
        if (rect.width < 1 || rect.height < 1) return;
        const pointer = new Vector2(((grab.x - rect.left) / rect.width) * 2 - 1, -((grab.y - rect.top) / rect.height) * 2 + 1);
        this.raycaster.setFromCamera(pointer, this.camera);
        const facing = new Vector3().subVectors(this.camera.position, this.controls.target).setY(0).normalize();
        const plane = new Plane().setFromNormalAndCoplanarPoint(facing, new Vector3(facing.x * 6, 0, facing.z * 6));
        const aim = new Vector3();
        if (!this.raycaster.ray.intersectPlane(plane, aim)) return;
        const time = performance.now() / 1000;
        const step = this.grabPoint ? Math.min(0.1, time - this.lastGrabTime) : 0;
        this.lastGrabTime = time;
        if (!this.grabPoint) {
            this.grabPoint = aim.clone();
        } else {
            this.grabPoint.lerp(aim, 1 - Math.exp(-step * 40));
        }
        const target = this.grabPoint.clone();
        this.grabStrain += (grab.strain - this.grabStrain) * (1 - Math.exp(-step * 25));
        const strain = this.grabStrain;
        const shake = strain * strain;
        this.model.rotation.z += -grab.pullX * 0.22 * strain + Math.sin(time * 9) * 0.02 * shake;
        this.model.rotation.x += grab.pullY * 0.12 * strain;
        this.model.position.x += Math.sin(time * 7) * 0.15 * shake;
        this.model.updateMatrixWorld(true);
        const local = this.model.worldToLocal(target.clone());
        for (const [part, side] of [['rightArm', -1], ['leftArm', 1]] as const) {
            const pivot = this.pivots[part];
            const reach = new Vector3(local.x - pivot[0] - side * 1.5, local.y - pivot[1], local.z - pivot[2]).normalize();
            this.parts[part].rotation.set(Math.atan2(-reach.z, -reach.y), 0, Math.asin(Math.max(-1, Math.min(1, reach.x))));
        }
        const head = this.pivots.head;
        const look = new Vector3(local.x - head[0], local.y - head[1] - 4, local.z - head[2]);
        this.parts.head.rotation.set(-Math.atan2(look.y, Math.hypot(look.x, look.z)) * 0.6, Math.atan2(look.x, look.z) * 0.6, 0);
        this.parts.rightLeg.rotation.z -= 0.15 * strain;
        this.parts.leftLeg.rotation.z += 0.15 * strain;
        this.parts.rightLeg.rotation.x += grab.pullY * 0.2 * strain;
        if (strain > 0.6 && time - this.lastGrabDust > 0.3) {
            this.lastGrabDust = time;
            this.pendingEffects.push(fx => {
                for (const foot of [fx.point('rightLeg', -2, 0.3, 0), fx.point('leftLeg', 2, 0.3, 0)]) {
                    fx.spawn({position: foot, velocity: [(Math.random() - 0.5) * 8, 2 + Math.random() * 3, (Math.random() - 0.5) * 8], gravity: 14, drag: 0.92, life: 0.6, size: 0.6, color: 0xb8ab94});
                }
            });
        }
    }

    /**
     * Lets the player react to the user in the skin library: the body swings out when the view is turned, falls over
     * when it is turned too fast, and the head turns a little towards a pointer close to it.
     */
    private applyMotion() {
        if (!this.idleGestures) {
            this.motionSettling = false;
            return;
        }
        const time = performance.now() / 1000;
        const step = this.lastMotionTime > 0 ? Math.min(0.1, time - this.lastMotionTime) : 0;
        this.lastMotionTime = time;
        const target = this.controls.target;
        const azimuth = Math.atan2(this.camera.position.x - target.x, this.camera.position.z - target.z);
        let turn = 0;
        if (this.lastAzimuth !== null && step > 0.001) {
            const delta = azimuth - this.lastAzimuth;
            turn = Math.atan2(Math.sin(delta), Math.cos(delta)) / step;
        }
        if (step > 0.001 || this.lastAzimuth === null) this.lastAzimuth = azimuth;
        const moved = this.cameraMoved || this.pointerMoved;
        this.cameraMoved = false;
        this.pointerMoved = false;
        const awake = this.sleepState === 'awake' && !this.grab && this.awayState === 'here';
        if (!awake) {
            this.spin = 0;
            this.lag = 0;
            this.lagVelocity = 0;
            this.dizziness = 0;
            this.headLook.set(0, 0);
            this.motionSettling = false;
            return;
        }
        if (step > 0.001) {
            this.spin += (turn - this.spin) * (1 - Math.exp(-step * 12));
            const goal = Math.max(-LAG_LIMIT, Math.min(LAG_LIMIT, this.spin * LAG_PER_SPIN));
            this.lagVelocity += ((goal - this.lag) * LAG_STIFFNESS - this.lagVelocity * LAG_DAMPING) * step;
            this.lag += this.lagVelocity * step;
            const fast = this.controls.enabled ? Math.max(0, Math.abs(this.spin) - SPIN_DIZZY) : 0;
            this.dizziness = Math.max(0, this.dizziness + fast * step - step * 2);
        }
        if (this.leaveSoon && !this.reaction && this.doorModel) {
            this.leaveSoon = false;
            this.startLeaving(time);
            this.motionSettling = false;
            return;
        }
        if (this.dizziness > DIZZY_FALL && !this.reaction) {
            this.dizziness = 0;
            this.fallCount++;
            if (this.fallCount >= this.angryAfter) {
                this.leaveSoon = true;
                this.leaveQuick = false;
            }
            this.reaction = SPIN_FALLS[Math.floor(Math.random() * SPIN_FALLS.length)] ?? null;
            this.reactionStart = time;
            resetRun(this.reactionRun);
            this.reactionAccessory = null;
            this.gesture = null;
        }
        const fling = Math.min(1, Math.abs(this.spin) / 10);
        this.model.rotation.y += this.lag * 0.12;
        this.parts.head.rotation.y += this.lag * 0.7;
        this.parts.leftArm.rotation.x += this.lag * 0.9;
        this.parts.rightArm.rotation.x -= this.lag * 0.9;
        this.parts.rightArm.rotation.z -= 0.5 * fling;
        this.parts.leftArm.rotation.z += 0.5 * fling;
        this.back.rotation.x += 0.6 * fling;
        const goal = this.lookGoal();
        if (step > 0.001) {
            this.headLook.x += (goal.x - this.headLook.x) * (1 - Math.exp(-step * 6));
            this.headLook.y += (goal.y - this.headLook.y) * (1 - Math.exp(-step * 6));
        }
        this.parts.head.rotation.y += this.headLook.x;
        this.parts.head.rotation.x += this.headLook.y;
        const looking = Math.abs(goal.x - this.headLook.x) > 0.002 || Math.abs(goal.y - this.headLook.y) > 0.002;
        const swinging = Math.abs(this.spin) > 0.02 || Math.abs(this.lag) > 0.002 || Math.abs(this.lagVelocity) > 0.01;
        this.motionSettling = moved || looking || swinging || this.dizziness > 0;
    }

    /**
     * @returns how far the head should turn towards the pointer: nothing while the player is busy or the pointer is far
     * from the head, a little more the closer it is
     */
    private lookGoal(): Vector2 {
        const goal = new Vector2();
        const pointer = this.pointerClient;
        if (!pointer || this.reaction || this.gesture) return goal;
        const rect = this.canvas.getBoundingClientRect();
        if (rect.width < 1 || rect.height < 1) return goal;
        this.model.updateMatrixWorld(true);
        const head = this.pivots.head;
        const center = this.model.localToWorld(new Vector3(head[0], head[1] + 4, head[2]));
        const screen = center.clone().project(this.camera);
        const headX = rect.left + (screen.x + 1) / 2 * rect.width;
        const headY = rect.top + (1 - screen.y) / 2 * rect.height;
        const reach = rect.height * LOOK_REACH;
        const distance = Math.hypot(pointer.x - headX, pointer.y - headY);
        if (distance >= reach) return goal;
        const weight = smoothStep(1 - distance / reach);
        const ndc = new Vector2(((pointer.x - rect.left) / rect.width) * 2 - 1, -((pointer.y - rect.top) / rect.height) * 2 + 1);
        this.raycaster.setFromCamera(ndc, this.camera);
        const facing = new Vector3().subVectors(this.camera.position, this.controls.target).setY(0).normalize();
        const plane = new Plane().setFromNormalAndCoplanarPoint(facing, center.clone().addScaledVector(facing, LOOK_DEPTH));
        const aim = new Vector3();
        if (!this.raycaster.ray.intersectPlane(plane, aim)) return goal;
        const local = this.model.worldToLocal(aim);
        const look = new Vector3(local.x - head[0], local.y - head[1] - 4, local.z - head[2]);
        const yaw = Math.atan2(look.x, look.z) * 0.5;
        const pitch = -Math.atan2(look.y, Math.hypot(look.x, look.z)) * 0.5;
        goal.set(Math.max(-LOOK_YAW, Math.min(LOOK_YAW, yaw)) * weight, Math.max(-LOOK_PITCH, Math.min(LOOK_PITCH, pitch)) * weight);
        return goal;
    }

    private applyReaction() {
        const reaction = this.reaction;
        if (!reaction) return;
        const seconds = performance.now() / 1000 - this.reactionStart;
        if (seconds >= reaction.duration) {
            this.reaction = null;
            return;
        }
        reaction.apply(seconds / reaction.duration, seconds, {parts: this.parts, model: this.model});
        this.zoomFor(reaction, seconds / reaction.duration);
        this.queueEffects(reaction, seconds, this.reactionRun);
        this.wear(this.reactionAccessory, seconds / reaction.duration, this.reactionRun);
    }

    /**
     * Remembers the effects of a gesture that are due now; they run once the model is posed.
     */
    private queueEffects(gesture: IdleGesture, seconds: number, run: EffectRun) {
        const effects = gesture.effects;
        if (!effects) return;
        const progress = seconds / gesture.duration;
        effects.forEach((effect, index) => {
            if (progress < effect.at) return;
            if (effect.every !== undefined && effect.until !== undefined) {
                if (progress > effect.until) return;
                const last = run.last.get(index);
                if (last !== undefined && seconds - last < effect.every) return;
                run.last.set(index, seconds);
            } else {
                if (run.fired.has(index)) return;
                run.fired.add(index);
            }
            this.pendingEffects.push(fx => effect.run(fx, seconds));
        });
    }

    private runEffects() {
        const effects = this.pendingEffects;
        if (!effects.length) return;
        this.pendingEffects = [];
        for (const effect of effects) {
            effect(this.effectContext);
        }
    }

    private pickGesture(time: number) {
        const today = new Date();
        const holiday = holidayOf(today);
        const festive = HOLIDAY_GESTURES.filter(gesture => gesture.holiday === holiday && gesture !== this.gesture);
        const season = seasonOf(today);
        const seasonal = SEASONAL_GESTURES.filter(gesture => gesture.season === season && gesture !== this.gesture);
        let pool = IDLE_GESTURES.filter(gesture => gesture !== this.gesture);
        if (festive.length && Math.random() < HOLIDAY_CHANCE) {
            pool = festive;
        } else if (seasonal.length && Math.random() < SEASONAL_CHANCE) {
            pool = seasonal;
        }
        this.gesture = pool[Math.floor(Math.random() * pool.length)] ?? null;
        this.gestureStart = time;
        resetRun(this.gestureRun);
        const gesture = this.gesture;
        this.gestureAccessory = gesture?.accessory && Math.random() < (gesture.accessoryChance ?? 1) ? gesture.accessory : null;
    }

    /**
     * Shows an accessory on the head for the current frame, it pops in at the start and out at the end of the gesture
     * with a small puff.
     *
     * @param progress how far the gesture is, from 0 to 1
     */
    private wear(kind: Accessory | null, progress: number, run: EffectRun) {
        if (!kind) return;
        let accessory = this.accessories.get(kind);
        if (!accessory) {
            accessory = buildAccessory(kind, this.accessoryMaterial);
            this.accessories.set(kind, accessory);
            this.parts.head.add(accessory);
        }
        const size = Math.min(1, progress / 0.07) * Math.min(1, (1 - progress) / 0.07);
        accessory.visible = size > 0.01;
        accessory.scale.setScalar(Math.max(0.01, size));
        if ((progress < 0.5 && run.puffs === 0) || (progress > 0.93 && run.puffs === 1)) {
            run.puffs++;
            this.pendingEffects.push(fx => {
                const top = fx.point('head', 0, 32, 0);
                for (let i = 0; i < 10; i++) {
                    fx.spawn({position: top, velocity: [(Math.random() - 0.5) * 10, Math.random() * 6, (Math.random() - 0.5) * 10], drag: 0.9, life: 0.5, size: 0.7, color: 0xf0f0f0});
                }
            });
        }
    }

    private schedulePause(time: number) {
        const [shortest, longest] = GESTURE_PAUSE;
        this.nextGestureAt = time + shortest + Math.random() * (longest - shortest);
    }

    private applyGesture(time: number) {
        if (!this.idleGestures || this.pose !== 'idle') return;
        if (this.reaction || this.grab || this.sleepState !== 'awake' || this.awayState !== 'here') {
            this.gesture = null;
            this.nextGestureAt = 0;
            return;
        }
        if (this.nextGestureAt === 0 || time < this.gestureStart) {
            this.gesture = null;
            this.gestureStart = time;
            if (this.gestureSoon) {
                this.gestureSoon = false;
                this.nextGestureAt = time + 0.8;
            } else {
                this.schedulePause(time);
            }
            return;
        }
        if (!this.gesture && time >= this.nextGestureAt) this.pickGesture(time);
        const gesture = this.gesture;
        if (!gesture) return;
        const seconds = time - this.gestureStart;
        if (seconds >= gesture.duration) {
            this.gesture = null;
            this.gestureStart = time;
            this.schedulePause(time);
            return;
        }
        gesture.apply(seconds / gesture.duration, seconds, {parts: this.parts, model: this.model});
        this.zoomFor(gesture, seconds / gesture.duration);
        this.queueEffects(gesture, seconds, this.gestureRun);
        this.wear(this.gestureAccessory, seconds / gesture.duration, this.gestureRun);
    }

    private applyPose(time: number) {
        for (const part of PART_IDS) this.parts[part].rotation.set(0, 0, 0);
        this.model.position.set(0, 0, 0);
        this.model.rotation.set(0, 0, 0);
        this.model.scale.set(1, 1, 1);
        this.model.rotation.order = 'XYZ';
        this.gestureZoom = 1;
        for (const accessory of this.accessories.values()) accessory.visible = false;
        this.back.rotation.set(0.12, 0, 0);
        this.back.scale.set(1, 1, 1);
        if (this.pose === 'walk') {
            const swing = Math.sin(time * 5.5) * 0.65;
            this.parts.rightLeg.rotation.x = swing;
            this.parts.leftLeg.rotation.x = -swing;
            this.parts.rightArm.rotation.x = -swing * 0.8;
            this.parts.leftArm.rotation.x = swing * 0.8;
            this.parts.head.rotation.y = Math.sin(time * 1.3) * 0.15;
            this.back.rotation.x = 0.2 + Math.abs(Math.sin(time * 5.5)) * 0.15;
        } else if (this.pose === 'idle') {
            const sway = Math.cos(time * 1.8) * 0.05 + 0.05;
            const drift = Math.sin(time * 1.34) * 0.05;
            const breath = Math.sin(time * 1.7) * 0.015;
            this.parts.rightArm.rotation.set(drift, 0, -sway - breath);
            this.parts.leftArm.rotation.set(-drift, 0, sway + breath);
            this.parts.head.rotation.set(Math.sin(time * 0.45) * 0.05 - breath, Math.sin(time * 0.6) * 0.14, 0);
            this.model.rotation.z = Math.sin(time * 0.37) * 0.012;
            this.applyGesture(time);
        } else if (this.pose === 'wave') {
            const raise = waveAmount(time);
            const sway = Math.cos(time * 1.8) * 0.05 + 0.05;
            const drift = Math.sin(time * 1.34) * 0.05;
            const shake = Math.sin(time * 14) * 0.3 * raise;
            this.parts.rightArm.rotation.set(drift * (1 - raise), 0, -sway - raise * 2.8 + shake);
            this.parts.leftArm.rotation.set(-drift, 0, sway);
            this.parts.head.rotation.set(Math.sin(time * 0.45) * 0.05 - raise * 0.06, Math.sin(time * 0.6) * 0.14 - raise * 0.18, raise * 0.08);
        } else if (this.pose === 'tpose') {
            this.parts.rightArm.rotation.z = -1.45;
            this.parts.leftArm.rotation.z = 1.45;
        }
        this.applyReaction();
        this.applyAway();
        this.applySleep();
        this.applyGrab();
        this.applyMotion();
        this.model.updateMatrixWorld(true);
        this.runEffects();
    }

    setBackAccessory(kind: BackAccessory, image: TextureImage | null) {
        for (const mesh of this.backMeshes) {
            mesh.removeFromParent();
            mesh.geometry.dispose();
        }
        this.backMeshes = [];
        this.backTexture?.dispose();
        this.backMaterial?.dispose();
        this.backTexture = null;
        this.backMaterial = null;
        if (kind === 'none') {
            this.requestRender();
            return;
        }
        image ??= defaultCape();
        const width = Math.max(64, image.width), height = Math.max(32, image.height, width / 2);
        const data = new Uint8Array(width * height * 4);
        for (let y = 0; y < image.height; y++) data.set(image.data.subarray(y * image.width * 4, (y + 1) * image.width * 4), y * width * 4);
        this.backTexture = new DataTexture(data, width, height, RGBAFormat, UnsignedByteType);
        this.backTexture.magFilter = NearestFilter;
        this.backTexture.minFilter = NearestFilter;
        this.backTexture.generateMipmaps = false;
        this.backTexture.flipY = false;
        this.backTexture.colorSpace = SRGBColorSpace;
        this.backTexture.needsUpdate = true;
        this.backMaterial = faceMaterial({map: this.backTexture, vertexColors: true, side: DoubleSide, alphaTest: 0.5});
        const add = (u: number, v: number, size: Vec3, min: Vec3, mirrored: boolean, rotation: Vec3, position: Vec3) => {
            const box: BoxDef = {id: -1, part: 'body', kind: 'base', min, size, inflate: 0, faces: buildFaces(u, v, size, min, mirrored)};
            const geometry = buildBoxGeometry(box, 64 * width / Math.max(64, width), 64 * height / Math.max(64, width), this.shading);
            const mesh = new Mesh(geometry, this.backMaterial!);
            mesh.rotation.set(...rotation);
            mesh.position.set(...position);
            this.back.add(mesh);
            this.backMeshes.push(mesh);
        };
        if (kind === 'cape') {
            add(0, 0, [10, 16, 1], [-5, -16, -0.5], false, [0, Math.PI, 0], [0, 0, -0.5]);
        } else {
            add(22, 0, [10, 20, 2], [-10, -20, -1], false, [0.26, 0, 0.26], [5, 0, -1]);
            add(22, 0, [10, 20, 2], [0, -20, -1], true, [0.26, 0, -0.26], [-5, 0, -1]);
        }
        this.applyPose(0);
        this.requestRender();
    }

    setVoxelOverlay(enabled: boolean) {
        if (this.voxel === enabled) return;
        this.voxel = enabled;
        if (enabled && this.lastComposite) this.buildVoxels(this.lastComposite);
        else this.clearVoxels();
        this.applyPartState();
    }

    private clearVoxels() {
        for (const batch of this.voxelBatches) {
            batch.mesh.removeFromParent();
            batch.mesh.dispose();
        }
        this.voxelBatches = [];
    }

    /**
     * @returns the unit cube every voxel is an instance of, with the light of each side as vertex colour
     */
    private voxelCube(): BufferGeometry {
        if (this.voxelGeometry) {
            return this.voxelGeometry;
        }
        const corners: Vec3[] = [[0, 0, 0], [1, 0, 0], [1, 1, 0], [0, 1, 0], [0, 0, 1], [1, 0, 1], [1, 1, 1], [0, 1, 1]];
        const quads: [number, number, number, number, number][] = [
            [4, 5, 6, 7, 1], [0, 3, 2, 1, 0.5], [0, 1, 5, 4, 0.75], [1, 2, 6, 5, 0.75], [2, 3, 7, 6, 0.75], [3, 0, 4, 7, 0.75]
        ];
        const positions: number[] = [];
        const colors: number[] = [];
        for (const [a, b, c, d, light] of quads) {
            for (const vertex of [a, b, c, a, c, d]) {
                positions.push(...corners[vertex]!);
                const value = this.shading ? light : 1;
                colors.push(value, value, value);
            }
        }
        const geometry = new BufferGeometry();
        geometry.setAttribute('position', new BufferAttribute(new Float32Array(positions), 3));
        geometry.setAttribute('color', new BufferAttribute(new Float32Array(colors), 3));
        this.voxelGeometry = geometry;
        return geometry;
    }

    /**
     * Builds one instanced mesh per outer layer box with a cube for every texel of it, so the cost does not depend on
     * how many texels are painted. Transparent texels are scaled to nothing.
     */
    private buildVoxels(composite: Uint8ClampedArray) {
        this.clearVoxels();
        const layout = this.layout;
        if (!layout) {
            return;
        }
        for (const box of layout.boxes) {
            if (box.kind !== 'overlay') {
                continue;
            }
            const starts: number[] = [];
            let count = 0;
            for (const face of box.faces) {
                starts.push(count);
                count += face.rect.w * face.rect.h;
            }
            if (count === 0) {
                continue;
            }
            const mesh = new InstancedMesh(this.voxelCube(), this.voxelMaterial, count);
            mesh.instanceMatrix.setUsage(DynamicDrawUsage);
            mesh.setColorAt(0, new Color());
            mesh.frustumCulled = false;
            this.voxelMaterial.side = DoubleSide;
            const pivot = pivotOf(box.part, layout);
            mesh.position.set(-pivot[0], -pivot[1], -pivot[2]);
            mesh.userData = {voxelPart: box.part};
            this.parts[box.part].add(mesh);
            this.voxelBatches.push({mesh, box, starts});
        }
        this.fillVoxels(composite, {x: 0, y: 0, w: layout.width, h: layout.height});
        this.applyVoxelVisibility();
    }

    /**
     * Updates the cubes of all texels inside a rectangle of the texture.
     */
    private updateVoxels(composite: Uint8ClampedArray, region: { x: number, y: number, w: number, h: number }) {
        const layout = this.layout;
        if (!layout) {
            return;
        }
        if (!this.voxelBatches.length) {
            this.buildVoxels(composite);
            return;
        }
        this.fillVoxels(composite, region);
    }

    private fillVoxels(composite: Uint8ClampedArray, region: { x: number, y: number, w: number, h: number }) {
        const layout = this.layout;
        if (!layout) {
            return;
        }
        const color = new Color();
        for (const batch of this.voxelBatches) {
            const box = batch.box;
            const matrices = batch.mesh.instanceMatrix.array as Float32Array;
            const rgb = batch.mesh.instanceColor!.array as Float32Array;
            const center: Vec3 = [box.min[0] + box.size[0] / 2, box.min[1] + box.size[1] / 2, box.min[2] + box.size[2] / 2];
            const inner = box.inflate - box.inflate * 0.6;
            const outer = box.inflate + box.inflate;
            const kInner: Vec3 = [0, 0, 0];
            const kOuter: Vec3 = [0, 0, 0];
            for (let axis = 0; axis < 3; axis++) {
                kInner[axis] = (box.size[axis]! + 2 * inner) / box.size[axis]!;
                kOuter[axis] = (box.size[axis]! + 2 * outer) / box.size[axis]!;
            }
            batch.box.faces.forEach((face, faceIndex) => {
                const x0 = Math.max(region.x, face.rect.x), x1 = Math.min(region.x + region.w, face.rect.x + face.rect.w);
                const y0 = Math.max(region.y, face.rect.y), y1 = Math.min(region.y + region.h, face.rect.y + face.rect.h);
                for (let y = y0; y < y1; y++) {
                    for (let x = x0; x < x1; x++) {
                        const s = x - face.rect.x, t = y - face.rect.y;
                        const slot = batch.starts[faceIndex]! + t * face.rect.w + s;
                        const o = slot * 16;
                        const index = y * layout.width + x;
                        if (composite[index * 4 + 3]! < 128) {
                            matrices.fill(0, o, o + 16);
                            continue;
                        }
                        color.setRGB(composite[index * 4]! / 255, composite[index * 4 + 1]! / 255, composite[index * 4 + 2]! / 255, SRGBColorSpace);
                        rgb[slot * 3] = color.r;
                        rgb[slot * 3 + 1] = color.g;
                        rgb[slot * 3 + 2] = color.b;
                        const ps = s / face.scale, pt = t / face.scale;
                        for (let axis = 0; axis < 3; axis++) {
                            const surface = face.origin[axis]! + ps * face.uAxis[axis]! + pt * face.vAxis[axis]! - center[axis]!;
                            const kMid = (kInner[axis]! + kOuter[axis]!) / 2;
                            matrices[o + axis] = face.uAxis[axis]! / face.scale * kMid;
                            matrices[o + 4 + axis] = face.vAxis[axis]! / face.scale * kMid;
                            matrices[o + 8 + axis] = surface * (kOuter[axis]! - kInner[axis]!);
                            matrices[o + 12 + axis] = center[axis]! + surface * kInner[axis]!;
                        }
                        matrices[o + 3] = 0;
                        matrices[o + 7] = 0;
                        matrices[o + 11] = 0;
                        matrices[o + 15] = 1;
                    }
                }
            });
            batch.mesh.instanceMatrix.needsUpdate = true;
            batch.mesh.instanceColor!.needsUpdate = true;
        }
    }

    private applyVoxelVisibility() {
        const state = this.partState;
        for (const {mesh} of this.voxelBatches) {
            const part = mesh.userData.voxelPart as PartId;
            const selected = !state || state.selected.includes(part);
            mesh.visible = (!state || state.overlay[part]) && (selected || state.mode !== 'hide') && !(state && !selected && state.mode === 'ghost');
        }
    }

    setShading(enabled: boolean) {
        if (this.shading === enabled) return;
        this.shading = enabled;
        if (this.voxelGeometry) {
            this.voxelGeometry.dispose();
            this.voxelGeometry = null;
            if (this.voxel && this.lastComposite) {
                this.buildVoxels(this.lastComposite);
            }
        }
        for (const mesh of this.meshes) {
            const box = mesh.userData.box as BoxDef;
            const colors = mesh.geometry.getAttribute('color') as BufferAttribute;
            box.faces.forEach((face, faceIndex) => {
                const value = enabled ? FACE_SHADE[face.dir] ?? 1 : 1;
                for (let v = 0; v < 4; v++) colors.setXYZ(faceIndex * 4 + v, value, value, value);
            });
            colors.needsUpdate = true;
        }
        this.requestRender();
    }

    updateTexture(composite: Uint8ClampedArray) {
        const layout = this.layout;
        if (!layout) {
            return;
        }
        this.updateTextureRegion(composite, {x: 0, y: 0, w: layout.width, h: layout.height});
    }

    /**
     * Copies only a rectangle of the finished texture to the graphics card, used while painting.
     */
    updateTextureRegion(composite: Uint8ClampedArray, region: { x: number, y: number, w: number, h: number }) {
        const layout = this.layout;
        const data = this.textureData;
        if (!layout || !data || !this.texture || data.length !== composite.length) return;
        for (let row = 0; row < region.h; row++) {
            const start = (region.y + row) * layout.width + region.x;
            this.copyTexels(composite, data, layout, start, start + region.w);
        }
        this.texture.needsUpdate = true;
        this.lastComposite = composite;
        if (this.voxel) this.updateVoxels(composite, region);
        this.requestRender();
    }

    private copyTexels(composite: Uint8ClampedArray, data: Uint8Array, layout: SkinLayout, from: number, to: number) {
        const width = layout.width;
        for (let i = from; i < to; i++) {
            const o = i * 4;
            const alpha = composite[o + 3]!;
            if (layout.pixelKind[i] === 1 && alpha < 255) {
                const x = i % width, y = Math.floor(i / width);
                const checker = (x + y) % 2 === 0 ? 92 : 70;
                const a = alpha / 255;
                data[o] = composite[o]! * a + checker * (1 - a);
                data[o + 1] = composite[o + 1]! * a + checker * (1 - a);
                data[o + 2] = composite[o + 2]! * a + checker * (1 - a);
                data[o + 3] = 255;
            } else {
                data[o] = composite[o]!;
                data[o + 1] = composite[o + 1]!;
                data[o + 2] = composite[o + 2]!;
                data[o + 3] = alpha;
            }
        }
    }

    setPartState(state: PartViewState) {
        this.partState = state;
        this.applyPartState();
    }

    private applyPartState() {
        const state = this.partState;
        for (const mesh of this.meshes) {
            const box = mesh.userData.box as BoxDef;
            const selected = !state || state.selected.includes(box.part);
            const overlayOn = !state || state.overlay[box.part];
            const isOverlay = box.kind === 'overlay';
            mesh.visible = true;
            mesh.material = isOverlay ? this.overlayMaterial! : this.baseMaterial!;
            if (isOverlay && !overlayOn) {
                mesh.visible = false;
                continue;
            }
            if (selected || !state) continue;
            if (state.mode === 'hide') {
                mesh.visible = false;
            } else if (state.mode === 'ghost') {
                if (isOverlay) mesh.visible = false;
                else mesh.material = this.ghostMaterial!;
            } else {
                mesh.material = isOverlay ? this.lockedOverlayMaterial! : this.lockedMaterial!;
            }
        }
        if (this.voxel) {
            for (const mesh of this.meshes) {
                if ((mesh.userData.box as BoxDef).kind === 'overlay' && mesh.visible && mesh.material !== this.lockedOverlayMaterial) mesh.material = this.hiddenMaterial;
            }
            this.applyVoxelVisibility();
        }
        this.requestRender();
    }

    pick(clientX: number, clientY: number, target: LayerTarget, composite: Uint8ClampedArray | null): Hit3D | null {
        const layout = this.layout;
        if (!layout) return null;
        const rect = this.canvas.getBoundingClientRect();
        const pointer = new Vector2(((clientX - rect.left) / rect.width) * 2 - 1, -((clientY - rect.top) / rect.height) * 2 + 1);
        this.raycaster.setFromCamera(pointer, this.camera);
        const state = this.partState;
        const candidates = this.meshes.filter(mesh => mesh.visible && mesh.material !== this.ghostMaterial);
        const hits = this.raycaster.intersectObjects(candidates, false);
        for (const hit of hits) {
            const box = (hit.object as Mesh).userData.box as BoxDef;
            if (!hit.uv || hit.faceIndex === undefined || hit.faceIndex === null) continue;
            const faceIndex = Math.floor(hit.faceIndex / 2);
            const face = box.faces[faceIndex];
            if (!face) continue;
            const x = clamp(Math.floor(hit.uv.x * layout.width), face.rect.x, face.rect.x + face.rect.w - 1);
            const y = clamp(Math.floor(hit.uv.y * layout.height), face.rect.y, face.rect.y + face.rect.h - 1);
            const locked = !!state && !state.selected.includes(box.part);

            if (box.kind === 'overlay') {
                if (target === 'base') continue;
                if (target === 'atlas') {
                    const alpha = composite ? composite[(y * layout.width + x) * 4 + 3]! : 255;
                    if (alpha === 0) continue;
                }
            } else if (target === 'overlay') {
                // the overlay shell of this part is hidden, nothing to paint on
                return null;
            }
            if (locked) return null;
            return {x, y, part: box.part, box, faceIndex};
        }
        return null;
    }

    pickPart(clientX: number, clientY: number): PartId | null {
        if (!this.model.visible) return null;
        const rect = this.canvas.getBoundingClientRect();
        const pointer = new Vector2(((clientX - rect.left) / rect.width) * 2 - 1, -((clientY - rect.top) / rect.height) * 2 + 1);
        this.raycaster.setFromCamera(pointer, this.camera);
        const hits = this.raycaster.intersectObjects(this.meshes.filter(mesh => mesh.visible), false);
        const box = hits[0] ? (hits[0].object as Mesh).userData.box as BoxDef : null;
        return box?.part ?? null;
    }

    setHover(hit: Hit3D | null) {
        if (!hit) {
            if (this.hoverLine.visible) {
                this.hoverLine.visible = false;
                this.requestRender();
            }
            return;
        }
        const face = hit.box.faces[hit.faceIndex]!;
        const s = hit.x - face.rect.x, t = hit.y - face.rect.y;
        const lift = 0.02;
        const extra = this.voxel && hit.box.kind === 'overlay' ? hit.box.inflate : 0;
        const mesh = this.meshes.find(candidate => candidate.userData.box === hit.box);
        const corners = [
            inflatedFacePoint(hit.box, face, s, t, extra),
            inflatedFacePoint(hit.box, face, s + 1, t, extra),
            inflatedFacePoint(hit.box, face, s + 1, t + 1, extra),
            inflatedFacePoint(hit.box, face, s, t + 1, extra)
        ];
        const positions = this.hoverLine.geometry.getAttribute('position') as BufferAttribute;
        const point = new Vector3();
        corners.forEach((corner, i) => {
            point.set(corner[0] + face.normal[0] * lift, corner[1] + face.normal[1] * lift, corner[2] + face.normal[2] * lift);
            if (mesh) point.applyMatrix4(mesh.matrixWorld);
            positions.setXYZ(i, point.x, point.y, point.z);
        });
        positions.needsUpdate = true;
        this.hoverLine.geometry.computeBoundingSphere();
        this.hoverLine.visible = true;
        this.requestRender();
    }

    private startAnimation() {
        if (this.ticking || this.animationFrame || this.disposed || (!isAnimated(this.pose) && !this.reaction && this.sleepState === 'awake' && !this.awayMoving && !this.particles.active && !this.grab && !this.motionSettling && !this.cameraMoved && !this.pointerMoved)) return;
        this.lastTick = performance.now();
        const tick = () => {
            this.animationFrame = 0;
            if (this.disposed || !this.visible) return;
            this.ticking = true;
            const now = performance.now();
            const animated = isAnimated(this.pose);
            let framing = false;
            let particles = false;
            try {
                this.applyPose(animated ? (now - this.animationStart) / 1000 : 0);
                const step = Math.min(0.1, (now - this.lastTick) / 1000);
                framing = this.updateFraming(step);
                particles = this.particles.update(step);
                this.lastTick = now;
                this.renderer.render(this.scene, this.camera);
            } finally {
                this.ticking = false;
            }
            if (animated || this.reaction || this.sleepState !== 'awake' || framing || particles || this.grab || this.motionSettling || this.cameraMoved || this.awayMoving) {
                this.animationFrame = requestAnimationFrame(tick);
            }
        };
        this.animationFrame = requestAnimationFrame(tick);
    }

    requestRender() {
        if (this.renderQueued || this.disposed) return;
        this.renderQueued = true;
        requestAnimationFrame(() => {
            this.renderQueued = false;
            if (!this.disposed && !this.contextLost) this.renderer.render(this.scene, this.camera);
        });
    }

    dispose() {
        this.disposed = true;
        window.removeEventListener('pointermove', this.onPointerMove);
        document.documentElement.removeEventListener('pointerleave', this.onPointerLeave);
        cancelAnimationFrame(this.animationFrame);
        this.clearVoxels();
        this.setBackAccessory('none', null);
        this.voxelGeometry?.dispose();
        this.bed?.group.traverse(object => {
            if (object instanceof Mesh) object.geometry.dispose();
        });
        this.door?.group.traverse(object => {
            if (object instanceof Mesh) object.geometry.dispose();
        });
        for (const accessory of this.accessories.values()) {
            accessory.traverse(object => {
                if (object instanceof Mesh) object.geometry.dispose();
            });
        }
        this.accessoryMaterial.dispose();
        for (const material of [this.bedMaterial, this.doorMaterial]) {
            material?.map?.dispose();
            material?.dispose();
        }
        if (this.knockTimer !== null) clearTimeout(this.knockTimer);
        this.particles.dispose();
        this.voxelMaterial.dispose();
        this.gridMaterial.dispose();
        this.hiddenMaterial.dispose();
        this.resizeObserver.disconnect();
        this.visibilityObserver.disconnect();
        this.controls.dispose();
        for (const mesh of this.meshes) mesh.geometry.dispose();
        this.hoverLine.geometry.dispose();
        (this.hoverLine.material as LineBasicMaterial).dispose();
        for (const material of [this.baseMaterial, this.overlayMaterial, this.ghostMaterial, this.lockedMaterial, this.lockedOverlayMaterial]) material?.dispose();
        this.texture?.dispose();
        this.renderer.dispose();
        this.canvas.remove();
    }
}

function defaultCape(): TextureImage {
    const width = 64, height = 32;
    const data = new Uint8ClampedArray(width * height * 4);
    for (let y = 0; y < height; y++) {
        for (let x = 0; x < width; x++) {
            const shade = 0x58 + ((x * 7 + y * 13) % 5) * 4 - (y > 14 ? 12 : 0);
            const i = (y * width + x) * 4;
            data[i] = shade;
            data[i + 1] = shade - 10;
            data[i + 2] = shade + 26;
            data[i + 3] = 255;
        }
    }
    return {width, height, data};
}

/**
 * @returns line segments along the texel borders of every face of a box, lifted slightly off the surface
 */
function buildGridGeometry(box: BoxDef): BufferGeometry {
    const lift = box.kind === 'overlay' ? 0.015 : 0.01;
    const positions: number[] = [];
    const add = (face: BoxDef['faces'][number], s0: number, t0: number, s1: number, t1: number) => {
        for (const [s, t] of [[s0, t0], [s1, t1]] as const) {
            const p = inflatedFacePoint(box, face, s, t);
            positions.push(p[0] + face.normal[0] * lift, p[1] + face.normal[1] * lift, p[2] + face.normal[2] * lift);
        }
    };
    for (const face of box.faces) {
        const w = face.rect.w, h = face.rect.h;
        for (let s = 0; s <= w; s++) {
            add(face, s, 0, s, h);
        }
        for (let t = 0; t <= h; t++) {
            add(face, 0, t, w, t);
        }
    }
    const geometry = new BufferGeometry();
    geometry.setAttribute('position', new BufferAttribute(new Float32Array(positions), 3));
    return geometry;
}

/**
 * @returns `true` for poses that move and need a render loop
 */
function isAnimated(pose: Pose): boolean {
    return pose === 'walk' || pose === 'idle' || pose === 'wave';
}

/**
 * @returns how far the arm of the wave pose is raised at a time in seconds: it goes up shortly after the start, waves
 * for a moment and comes down again, then the pose stays like `idle`
 */
function waveAmount(time: number): number {
    const up = Math.min(1, Math.max(0, (time - 0.5) / 0.35));
    const down = Math.min(1, Math.max(0, (time - 1.8) / 0.4));
    const value = up * (1 - down);
    return value * value * (3 - 2 * value);
}

/**
 * @returns a smooth step from 0 to 1
 */
function smoothStep(value: number): number {
    const clamped = Math.min(1, Math.max(0, value));
    return clamped * clamped * (3 - 2 * clamped);
}

/**
 * Builds a box of an accessory with a plain colour, shaded per side like the player model.
 *
 * @param size the size in model pixels
 * @param center the centre in model pixels
 * @param color the colour as `0xRRGGBB`
 */
function colorBox(material: MeshBasicMaterial, size: Vec3, center: Vec3, color: number): Mesh {
    const geometry = new BoxGeometry(size[0], size[1], size[2]);
    const shades = [0.78, 0.78, 1, 0.5, 0.9, 0.66];
    const base = new Color(color);
    const colors = new Float32Array(24 * 3);
    for (let face = 0; face < 6; face++) {
        for (let corner = 0; corner < 4; corner++) {
            const o = (face * 4 + corner) * 3;
            colors[o] = base.r * shades[face]!;
            colors[o + 1] = base.g * shades[face]!;
            colors[o + 2] = base.b * shades[face]!;
        }
    }
    geometry.setAttribute('color', new BufferAttribute(colors, 3));
    const mesh = new Mesh(geometry, material);
    mesh.position.set(center[0], center[1], center[2]);
    return mesh;
}

/** The bed of the sleep animation and its blanket, which is pulled up over the player. */
interface Bed {
    group: Group;
    blanket: Group;
}

/** The door the player storms off through and the leaf that slides open. */
interface Door {
    group: Group;
    leaf: Group;
    /** Where the leaf hangs when the door is shut, as in the model. */
    leafBase: Vector3;
}

/** Something that happens at a moment while the player storms off or comes back. */
interface AwayEvent {
    /** When it happens, in seconds. */
    at: number;
    /** Runs the effect. */
    run: (fx: EffectContext) => void;
}

/**
 * @returns a random whole number from the first to the second number of the range, both included
 */
function randomBetween(range: [number, number]): number {
    return range[0] + Math.floor(Math.random() * (range[1] - range[0] + 1));
}

/**
 * Builds an accessory from boxes, in the coordinates of the head: the neck at the origin, the head from 0 to 8 high and
 * from -4 to 4 wide and deep, the face towards positive z.
 */
function buildAccessory(kind: Accessory, material: MeshBasicMaterial): Group {
    const group = new Group();
    const add = (size: Vec3, center: Vec3, color: number) => group.add(colorBox(material, size, center, color));
    if (kind === 'santaHat') {
        add([9.6, 2, 9.6], [0, 8.4, 0], 0xf4f1ea);
        add([8.4, 2.6, 8.4], [0, 10.6, 0], 0xc8202a);
        add([6.4, 2.4, 6.4], [-0.6, 12.8, 0.2], 0xc8202a);
        add([4.4, 2.2, 4.4], [-1.6, 14.7, 0.6], 0xb51b24);
        add([2.8, 2, 2.8], [-3, 16.1, 1], 0xb51b24);
        add([2.4, 2.4, 2.4], [-4.5, 16.2, 1.4], 0xffffff);
    } else {
        add([9.4, 9, 9.4], [0, 4.3, 0], 0xe8811f);
        for (const x of [-2.4, 2.4]) {
            add([1, 9.1, 9.5], [x, 4.3, 0], 0xcf6d14);
        }
        add([2, 1.6, 0.3], [-2, 5.8, 4.75], 0xffc23a);
        add([2, 1.6, 0.3], [2, 5.8, 4.75], 0xffc23a);
        add([1, 1, 0.3], [0, 4.3, 4.75], 0xffc23a);
        add([5.2, 1.4, 0.3], [0, 2.4, 4.75], 0xffc23a);
        add([0.9, 0.6, 0.35], [-1.1, 3, 4.76], 0xe8811f);
        add([0.9, 0.6, 0.35], [1.1, 1.8, 4.76], 0xe8811f);
        add([1.4, 2.2, 1.4], [0.3, 9.8, 0], 0x4a7a2a);
        add([2.2, 0.4, 1.2], [1.5, 9.3, 0.5], 0x5f9a35);
    }
    group.visible = false;
    return group;
}

/** The mouse pointer the player holds on to. */
export interface CursorGrab {
    /** Where the pointer is, in screen pixels. */
    x: number;
    y: number;
    /** How hard the user pulls, from 0 to 1. */
    strain: number;
    /** The direction of the pull, from -1 to 1 (right and down are positive). */
    pullX: number;
    pullY: number;
}

/** Which effects of a running gesture already happened. */
interface EffectRun {
    /** The effects that happen once and are done. */
    fired: Set<number>;
    /** When repeating effects happened last, in seconds since the gesture started. */
    last: Map<number, number>;
    /** How many puffs the accessory of the gesture made: when it appeared and when it vanished. */
    puffs: number;
}

/**
 * Forgets the effects of the last gesture, before a new one starts.
 */
function resetRun(run: EffectRun): void {
    run.fired.clear();
    run.last.clear();
    run.puffs = 0;
}

function clamp(value: number, min: number, max: number): number {
    return value < min ? min : value > max ? max : value;
}

function pivotOf(part: PartId, layout: SkinLayout): Vec3 {
    const arm = layout.model === 'slim' ? 5.5 : 6;
    switch (part) {
        case 'head':
            return [0, 24, 0];
        case 'rightArm':
            return [-arm, 22, 0];
        case 'leftArm':
            return [arm, 22, 0];
        case 'rightLeg':
            return [-2, 12, 0];
        case 'leftLeg':
            return [2, 12, 0];
        default:
            return [0, 12, 0];
    }
}

function faceMaterial(parameters: MeshBasicMaterialParameters): MeshBasicMaterial {
    const material = new MeshBasicMaterial(parameters);
    material.onBeforeCompile = shader => {
        shader.vertexShader = shader.vertexShader
            .replace('void main() {', 'attribute vec4 uvBounds;\nvarying vec4 vUvBounds;\nvoid main() {')
            .replace('#include <uv_vertex>', '#include <uv_vertex>\n\tvUvBounds = uvBounds;');
        shader.fragmentShader = shader.fragmentShader
            .replace('void main() {', 'varying vec4 vUvBounds;\nvoid main() {')
            .replace('#include <map_fragment>', '#ifdef USE_MAP\n\tdiffuseColor *= texture2D( map, clamp( vMapUv, vUvBounds.xy, vUvBounds.zw ) );\n#endif');
    };
    material.customProgramCacheKey = () => 'skin-face-clamp';
    return material;
}

function buildBoxGeometry(box: BoxDef, textureWidth: number, textureHeight: number, shading: boolean): BufferGeometry {
    const positions = new Float32Array(6 * 4 * 3);
    const uvs = new Float32Array(6 * 4 * 2);
    const bounds = new Float32Array(6 * 4 * 4);
    const colors = new Float32Array(6 * 4 * 3);
    const indices: number[] = [];
    box.faces.forEach((face, faceIndex) => {
        const {w, h} = face.rect;
        const corners: [number, number][] = [[0, 0], [w, 0], [0, h], [w, h]];
        corners.forEach(([s, t], v) => {
            const p = inflatedFacePoint(box, face, s, t);
            const vertex = faceIndex * 4 + v;
            positions.set(p, vertex * 3);
            uvs[vertex * 2] = (face.rect.x + s) / textureWidth;
            uvs[vertex * 2 + 1] = (face.rect.y + t) / textureHeight;
            bounds.set([(face.rect.x + 0.5) / textureWidth, (face.rect.y + 0.5) / textureHeight, (face.rect.x + Math.max(0.5, w - 0.5)) / textureWidth, (face.rect.y + Math.max(0.5, h - 0.5)) / textureHeight], vertex * 4);
            const value = shading ? FACE_SHADE[face.dir] ?? 1 : 1;
            colors.set([value, value, value], vertex * 3);
        });
        const base = faceIndex * 4;
        const a = new Vector3(...inflatedFacePoint(box, face, 0, 0));
        const b = new Vector3(...inflatedFacePoint(box, face, w, 0));
        const c = new Vector3(...inflatedFacePoint(box, face, 0, h));
        const normal = new Vector3(...face.normal);
        const winding = new Vector3().subVectors(b, a).cross(new Vector3().subVectors(c, a)).dot(normal);
        if (winding > 0) indices.push(base, base + 1, base + 2, base + 2, base + 1, base + 3);
        else indices.push(base, base + 2, base + 1, base + 1, base + 2, base + 3);
    });
    const geometry = new BufferGeometry();
    geometry.setAttribute('position', new BufferAttribute(positions, 3));
    geometry.setAttribute('uv', new BufferAttribute(uvs, 2));
    geometry.setAttribute('uvBounds', new BufferAttribute(bounds, 4));
    geometry.setAttribute('color', new BufferAttribute(colors, 3));
    geometry.setIndex(indices);
    geometry.computeBoundingSphere();
    return geometry;
}

