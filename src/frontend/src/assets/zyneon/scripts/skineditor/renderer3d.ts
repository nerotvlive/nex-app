import {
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
import {CLICK_REACTIONS, ENTRANCE_GESTURES, GESTURE_PAUSE, IDLE_GESTURES, type IdleGesture} from "./gestures.ts";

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
const TURNTABLE_POLAR = Math.PI / 2 - 0.18;
const TURNTABLE_AZIMUTH = 0.6;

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
        this.controls.addEventListener('change', () => this.requestRender());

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
        const height = 36, width = 22;
        const distance = Math.max(height / 2 / Math.tan(halfFov), width / 2 / (Math.tan(halfFov) * this.camera.aspect)) * 1.08;
        const angle = Math.atan2(this.camera.position.x - this.controls.target.x, this.camera.position.z - this.controls.target.z);
        const azimuth = Number.isFinite(angle) ? angle : 0.5;
        this.camera.position.set(Math.sin(azimuth) * Math.sin(TURNTABLE_POLAR) * distance, TARGET_Y + Math.cos(TURNTABLE_POLAR) * distance, Math.cos(azimuth) * Math.sin(TURNTABLE_POLAR) * distance);
        this.controls.target.set(0, TARGET_Y, 0);
        this.controls.update();
        this.requestRender();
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
        for (const part of PART_IDS) this.parts[part].position.set(...pivotOf(part, layout));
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
        this.idleGestures = enabled;
        this.gestureSoon = enabled && soon;
        this.gesture = null;
        this.nextGestureAt = 0;
    }

    /**
     * Lets the player react to a click with a short startled movement, in every pose.
     */
    react() {
        if (this.disposed) return;
        const choices = CLICK_REACTIONS.filter(reaction => reaction !== this.reaction);
        this.reaction = choices[Math.floor(Math.random() * choices.length)] ?? null;
        this.reactionStart = performance.now() / 1000;
        this.startAnimation();
    }

    /**
     * Lets the player come into the view with a random entrance, for example walking in or falling down, in every pose.
     * Call it once the skin is shown.
     */
    playEntrance() {
        if (this.disposed) return;
        this.reaction = ENTRANCE_GESTURES[Math.floor(Math.random() * ENTRANCE_GESTURES.length)] ?? null;
        this.reactionStart = performance.now() / 1000;
        this.applyPose(isAnimated(this.pose) ? (performance.now() - this.animationStart) / 1000 : 0);
        this.gestureStart = 0;
        this.nextGestureAt = 0;
        this.gestureSoon = false;
        this.startAnimation();
        this.requestRender();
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
    }

    private pickGesture(time: number) {
        const choices = IDLE_GESTURES.filter(gesture => gesture !== this.gesture);
        this.gesture = choices[Math.floor(Math.random() * choices.length)] ?? null;
        this.gestureStart = time;
    }

    private schedulePause(time: number) {
        const [shortest, longest] = GESTURE_PAUSE;
        this.nextGestureAt = time + shortest + Math.random() * (longest - shortest);
    }

    private applyGesture(time: number) {
        if (!this.idleGestures || this.pose !== 'idle') return;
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
    }

    private applyPose(time: number) {
        for (const part of PART_IDS) this.parts[part].rotation.set(0, 0, 0);
        this.model.position.set(0, 0, 0);
        this.model.rotation.set(0, 0, 0);
        this.model.scale.set(1, 1, 1);
        this.back.rotation.set(0.12, 0, 0);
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
            this.parts.rightArm.rotation.set(drift, 0, -sway);
            this.parts.leftArm.rotation.set(-drift, 0, sway);
            this.parts.head.rotation.set(Math.sin(time * 0.45) * 0.05, Math.sin(time * 0.6) * 0.14, 0);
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
        this.model.updateMatrixWorld(true);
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
        if (this.animationFrame || this.disposed || (!isAnimated(this.pose) && !this.reaction)) return;
        const tick = () => {
            this.animationFrame = 0;
            if (this.disposed || !this.visible) return;
            const animated = isAnimated(this.pose);
            this.applyPose(animated ? (performance.now() - this.animationStart) / 1000 : 0);
            this.renderer.render(this.scene, this.camera);
            if (animated || this.reaction) {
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
        cancelAnimationFrame(this.animationFrame);
        this.clearVoxels();
        this.setBackAccessory('none', null);
        this.voxelGeometry?.dispose();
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

