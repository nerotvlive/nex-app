import {
    type FaceDir,
    type LayerTarget,
    PART_IDS,
    type PartId,
    type Rect,
    type SkinFormat,
    type SkinLayerKind,
    type SkinModel,
    type Vec3
} from "./types.ts";

/**
 * A face of a box and where it lies on the texture: `rect` is the texture area, `origin`, `uAxis` and `vAxis` place
 * its texels in model space.
 */
export interface FaceDef {
    /** Texels per model pixel: 1 for a 64 pixel wide texture, 2 for 128 and so on. `rect` is in texels. */
    scale: number;
    dir: FaceDir;
    normal: Vec3;
    rect: Rect;
    origin: Vec3;
    uAxis: Vec3;
    vAxis: Vec3;
}

/** A box of the player model: the base or the overlay of a body part with its six faces. */
export interface BoxDef {
    id: number;
    part: PartId;
    kind: SkinLayerKind;
    min: Vec3;
    size: Vec3;
    inflate: number;
    faces: FaceDef[];
}

/**
 * Everything the editor needs to know about a texture format and model, precomputed once. The pixel tables have one
 * entry per texture pixel (`y * width + x`): which part, layer kind, box and face it belongs to, its mirrored pixel,
 * its centre in model space, and where base and overlay coordinates lie on the texture.
 */
export interface SkinLayout {
    format: SkinFormat;
    model: SkinModel;
    /** Texels per model pixel: 1 for a 64 pixel wide texture, 2 for 128 and so on. */
    scale: number;
    width: number;
    height: number;
    boxes: BoxDef[];
    pixelParts: Uint8Array;
    pixelPart: Int8Array;
    pixelKind: Uint8Array;
    pixelActive: Uint8Array;
    pixelFace: Int16Array;
    mirror: Int32Array;
    overlayOffset: Record<PartId, number | null>;
    destBase: Int32Array;
    destOverlay: Int32Array;
    pixelBox: Int16Array;
    texelCenter: Float32Array;
    boxPixels: number[][];
}

/**
 * The order of the faces in {@link BoxDef.faces}.
 */
export const FACE_ORDER: readonly FaceDir[] = ['top', 'bottom', 'right', 'front', 'left', 'back'];

interface PartUv {
    base: [number, number];
    overlay: [number, number] | null;
    mirrored?: boolean;
}

const MODERN_UV: Record<PartId, PartUv> = {
    head: {base: [0, 0], overlay: [32, 0]},
    body: {base: [16, 16], overlay: [16, 32]},
    rightArm: {base: [40, 16], overlay: [40, 32]},
    leftArm: {base: [32, 48], overlay: [48, 48]},
    rightLeg: {base: [0, 16], overlay: [0, 32]},
    leftLeg: {base: [16, 48], overlay: [0, 48]}
};

const LEGACY_UV: Record<PartId, PartUv> = {
    head: {base: [0, 0], overlay: [32, 0]},
    body: {base: [16, 16], overlay: null},
    rightArm: {base: [40, 16], overlay: null},
    leftArm: {base: [40, 16], overlay: null, mirrored: true},
    rightLeg: {base: [0, 16], overlay: null},
    leftLeg: {base: [0, 16], overlay: null, mirrored: true}
};

/** The part on the other side of the body, used for mirrored painting. */
export const MIRROR_PART: Record<PartId, PartId> = {
    head: 'head',
    body: 'body',
    rightArm: 'leftArm',
    leftArm: 'rightArm',
    rightLeg: 'leftLeg',
    leftLeg: 'rightLeg'
};

/** How far the overlay box of a part sticks out of the base box, in pixels. */
export const OVERLAY_INFLATE: Record<PartId, number> = {
    head: 0.5,
    body: 0.25,
    rightArm: 0.25,
    leftArm: 0.25,
    rightLeg: 0.25,
    leftLeg: 0.25
};

/**
 * @returns the size and position of a body part in model space
 */
export function partBox(part: PartId, model: SkinModel): { size: Vec3, min: Vec3 } {
    const armWidth = model === 'slim' ? 3 : 4;
    switch (part) {
        case 'head':
            return {size: [8, 8, 8], min: [-4, 24, -4]};
        case 'body':
            return {size: [8, 12, 4], min: [-4, 12, -2]};
        case 'rightArm':
            return {size: [armWidth, 12, 4], min: [-4 - armWidth, 12, -2]};
        case 'leftArm':
            return {size: [armWidth, 12, 4], min: [4, 12, -2]};
        case 'rightLeg':
            return {size: [4, 12, 4], min: [-4, 0, -2]};
        case 'leftLeg':
            return {size: [4, 12, 4], min: [0, 0, -2]};
    }
}

/** The largest scale of a texture: 16 gives 1024 pixels, the limit of the editor. */
export const MAX_SKIN_SCALE = 16;

/**
 * @param scale texels per model pixel, 1 for the standard size
 * @returns the texture width: 64 pixels times the scale
 */
export function skinWidth(scale: number = 1): number {
    return 64 * scale;
}

/**
 * @param scale texels per model pixel, 1 for the standard size
 * @returns the texture height of a format: 64 or 32 pixels times the scale
 */
export function skinHeight(format: SkinFormat, scale: number = 1): number {
    return (format === 'legacy' ? 32 : 64) * scale;
}

/**
 * Finds the format and scale of a skin texture from its size: a multiple of 64 pixels wide and either as high (modern)
 * or half as high (legacy).
 *
 * @returns the format and scale, `null` if the size is not a skin size
 */
export function detectSkinSize(width: number, height: number): { format: SkinFormat, scale: number } | null {
    if (!Number.isInteger(width) || !Number.isInteger(height) || width < 64 || width % 64 !== 0) return null;
    const scale = width / 64;
    if (scale > MAX_SKIN_SCALE) return null;
    if (height === width) return {format: 'modern', scale};
    if (height * 2 === width) return {format: 'legacy', scale};
    return null;
}

/**
 * Creates the six faces of a box whose texture net starts at `u`, `v`.
 *
 * @param mirrored `true` for the left arm and leg of legacy skins, which reuse the right ones mirrored
 * @param scale texels per model pixel, `u` and `v` are in model pixels and the rectangles of the faces in texels
 */
export function buildFaces(u: number, v: number, size: Vec3, min: Vec3, mirrored: boolean, scale: number = 1): FaceDef[] {
    const [w, h, d] = size;
    const [x0, y0, z0] = min;
    const x1 = x0 + w, y1 = y0 + h, z1 = z0 + d;
    const k = scale;
    const faces: FaceDef[] = [
        {scale, dir: 'top', normal: [0, 1, 0], rect: {x: (u + d) * k, y: v * k, w: w * k, h: d * k}, origin: [x0, y1, z0], uAxis: [1, 0, 0], vAxis: [0, 0, 1]},
        {scale, dir: 'bottom', normal: [0, -1, 0], rect: {x: (u + d + w) * k, y: v * k, w: w * k, h: d * k}, origin: [x0, y0, z0], uAxis: [1, 0, 0], vAxis: [0, 0, 1]},
        {scale, dir: 'right', normal: [-1, 0, 0], rect: {x: u * k, y: (v + d) * k, w: d * k, h: h * k}, origin: [x0, y1, z0], uAxis: [0, 0, 1], vAxis: [0, -1, 0]},
        {scale, dir: 'front', normal: [0, 0, 1], rect: {x: (u + d) * k, y: (v + d) * k, w: w * k, h: h * k}, origin: [x0, y1, z1], uAxis: [1, 0, 0], vAxis: [0, -1, 0]},
        {scale, dir: 'left', normal: [1, 0, 0], rect: {x: (u + d + w) * k, y: (v + d) * k, w: d * k, h: h * k}, origin: [x1, y1, z1], uAxis: [0, 0, -1], vAxis: [0, -1, 0]},
        {scale, dir: 'back', normal: [0, 0, -1], rect: {x: (u + 2 * d + w) * k, y: (v + d) * k, w: w * k, h: h * k}, origin: [x1, y1, z0], uAxis: [-1, 0, 0], vAxis: [0, -1, 0]}
    ];
    if (mirrored) {
        for (const face of faces) {
            face.origin[0] = x0 + x1 - face.origin[0];
            face.uAxis[0] = -face.uAxis[0];
            face.normal[0] = -face.normal[0];
            if (face.dir === 'right') face.dir = 'left';
            else if (face.dir === 'left') face.dir = 'right';
        }
        const right = faces[2]!;
        faces[2] = faces[4]!;
        faces[4] = right;
    }
    return faces;
}

/**
 * @param scale texels per model pixel
 * @returns the base and overlay boxes of all parts that exist in the format
 */
export function buildBoxes(format: SkinFormat, model: SkinModel, scale: number = 1): BoxDef[] {
    const uvs = format === 'legacy' ? LEGACY_UV : MODERN_UV;
    const boxes: BoxDef[] = [];
    for (const kind of ['base', 'overlay'] as SkinLayerKind[]) {
        for (const part of PART_IDS) {
            const uv = uvs[part];
            const origin = kind === 'base' ? uv.base : uv.overlay;
            if (!origin) continue;
            const {size, min} = partBox(part, model);
            boxes.push({
                id: boxes.length,
                part,
                kind,
                min,
                size,
                inflate: kind === 'overlay' ? OVERLAY_INFLATE[part] : 0,
                faces: buildFaces(origin[0], origin[1], size, min, uv.mirrored === true, scale)
            });
        }
    }
    return boxes;
}

/**
 * @returns the point in model space at texel position `s`, `t` of a face
 */
export function facePoint(face: FaceDef, s: number, t: number): Vec3 {
    s /= face.scale;
    t /= face.scale;
    return [
        face.origin[0] + s * face.uAxis[0] + t * face.vAxis[0],
        face.origin[1] + s * face.uAxis[1] + t * face.vAxis[1],
        face.origin[2] + s * face.uAxis[2] + t * face.vAxis[2]
    ];
}

/**
 * Like {@link facePoint}, moved outwards by the inflation of the box (and `extra`), for overlays.
 */
export function inflatedFacePoint(box: BoxDef, face: FaceDef, s: number, t: number, extra: number = 0): Vec3 {
    const p = facePoint(face, s, t);
    const grow = box.inflate + extra;
    if (grow === 0) return p;
    const out: Vec3 = [0, 0, 0];
    for (let i = 0; i < 3; i++) {
        const size = box.size[i]!;
        const center = box.min[i]! + size / 2;
        out[i] = center + (p[i]! - center) * ((size + 2 * grow) / size);
    }
    return out;
}

/**
 * @returns the texel position on a face of a point in model space, the reverse of {@link facePoint}
 */
export function faceTexel(face: FaceDef, p: Vec3): [number, number] {
    const dx = p[0] - face.origin[0], dy = p[1] - face.origin[1], dz = p[2] - face.origin[2];
    return [
        (dx * face.uAxis[0] + dy * face.uAxis[1] + dz * face.uAxis[2]) * face.scale,
        (dx * face.vAxis[0] + dy * face.vAxis[1] + dz * face.vAxis[2]) * face.scale
    ];
}

function sameVec(a: Vec3, b: Vec3): boolean {
    return a[0] === b[0] && a[1] === b[1] && a[2] === b[2];
}

/**
 * @returns the face of a box that points in the direction
 */
export function findFaceByNormal(box: BoxDef, normal: Vec3): FaceDef | undefined {
    return box.faces.find(face => sameVec(face.normal, normal));
}

/**
 * @returns the box of a part and layer kind, `undefined` if the format has none
 */
export function findBox(boxes: BoxDef[], part: PartId, kind: SkinLayerKind): BoxDef | undefined {
    return boxes.find(box => box.part === part && box.kind === kind);
}

const layoutCache = new Map<string, SkinLayout>();

/** How many layouts stay cached, the larger ones are big. */
const LAYOUT_CACHE_SIZE = 8;

/**
 * @param scale texels per model pixel, 1 for the standard 64 pixel wide texture
 * @returns the layout of a format, model and scale, created once and cached
 */
export function getLayout(format: SkinFormat, model: SkinModel, scale: number = 1): SkinLayout {
    const key = format + ':' + model + ':' + scale;
    let layout = layoutCache.get(key);
    if (layout) {
        layoutCache.delete(key);
        layoutCache.set(key, layout);
        return layout;
    }
    layout = createLayout(format, model, scale);
    layoutCache.set(key, layout);
    while (layoutCache.size > LAYOUT_CACHE_SIZE) {
        const oldest = layoutCache.keys().next().value;
        if (oldest === undefined) break;
        layoutCache.delete(oldest);
    }
    return layout;
}

function createLayout(format: SkinFormat, model: SkinModel, scale: number): SkinLayout {
    const width = skinWidth(scale);
    const height = skinHeight(format, scale);
    const size = width * height;
    const boxes = buildBoxes(format, model, scale);

    const pixelParts = new Uint8Array(size);
    const pixelPart = new Int8Array(size).fill(-1);
    const pixelKind = new Uint8Array(size);
    const pixelActive = new Uint8Array(size);
    const pixelFace = new Int16Array(size).fill(-1);
    const mirror = new Int32Array(size).fill(-1);

    for (const unionModel of ['classic', 'slim'] as SkinModel[]) {
        for (const box of buildBoxes(format, unionModel, scale)) {
            const partIndex = PART_IDS.indexOf(box.part);
            for (const face of box.faces) {
                forEachTexel(face.rect, width, height, (index) => {
                    pixelParts[index] = pixelParts[index]! | (1 << partIndex);
                    if (pixelPart[index] === -1) pixelPart[index] = partIndex;
                    pixelKind[index] = box.kind === 'base' ? 1 : 2;
                });
            }
        }
    }

    for (const box of boxes) {
        box.faces.forEach((face, faceIndex) => {
            forEachTexel(face.rect, width, height, (index) => {
                pixelActive[index] = 1;
                if (pixelFace[index] === -1) pixelFace[index] = box.id * 6 + faceIndex;
            });
        });
    }
    for (const box of boxes) {
        const target = findBox(boxes, MIRROR_PART[box.part], box.kind);
        if (!target) continue;
        for (const face of box.faces) {
            const targetFace = findFaceByNormal(target, [-face.normal[0], face.normal[1], face.normal[2]]);
            if (!targetFace) continue;
            for (let t = 0; t < face.rect.h; t++) {
                for (let s = 0; s < face.rect.w; s++) {
                    const p = facePoint(face, s + 0.5, t + 0.5);
                    const [ms, mt] = faceTexel(targetFace, [-p[0], p[1], p[2]]);
                    const tx = Math.floor(ms), ty = Math.floor(mt);
                    if (tx < 0 || ty < 0 || tx >= targetFace.rect.w || ty >= targetFace.rect.h) continue;
                    const from = (face.rect.y + t) * width + face.rect.x + s;
                    const to = (targetFace.rect.y + ty) * width + targetFace.rect.x + tx;
                    if (from < size && to < size) mirror[from] = to;
                }
            }
        }
    }

    const overlayOffset = {} as Record<PartId, number | null>;
    const uvs = format === 'legacy' ? LEGACY_UV : MODERN_UV;
    for (const part of PART_IDS) {
        const uv = uvs[part];
        overlayOffset[part] = uv.overlay && !uv.mirrored
            ? ((uv.overlay[1] - uv.base[1]) * width + (uv.overlay[0] - uv.base[0])) * scale
            : null;
    }

    const destBase = new Int32Array(size).fill(-1);
    const destOverlay = new Int32Array(size).fill(-1);
    for (let i = 0; i < size; i++) {
        if (pixelKind[i] !== 1) continue;
        destBase[i] = i;
        const part = pixelPart[i]!;
        const offset = part >= 0 ? overlayOffset[PART_IDS[part]!] : null;
        if (offset !== null && offset !== undefined) {
            const target = i + offset;
            if (target >= 0 && target < size && pixelKind[target] === 2) destOverlay[i] = target;
        }
    }

    const pixelBox = new Int16Array(size).fill(-1);
    const texelCenter = new Float32Array(size * 3).fill(NaN);
    const boxPixels: number[][] = boxes.map(() => []);
    for (const box of boxes) {
        for (const face of box.faces) {
            for (let t = 0; t < face.rect.h; t++) {
                for (let s = 0; s < face.rect.w; s++) {
                    const index = (face.rect.y + t) * width + face.rect.x + s;
                    if (index >= size || pixelBox[index] !== -1) continue;
                    pixelBox[index] = box.id;
                    texelCenter.set(facePoint(face, s + 0.5, t + 0.5), index * 3);
                    boxPixels[box.id]!.push(index);
                }
            }
        }
    }

    return {
        format, model, scale, width, height, boxes,
        pixelParts, pixelPart, pixelKind, pixelActive, pixelFace, mirror,
        overlayOffset, destBase, destOverlay, pixelBox, texelCenter, boxPixels
    };
}

function forEachTexel(rect: Rect, width: number, height: number, callback: (index: number) => void) {
    for (let y = rect.y; y < rect.y + rect.h; y++) {
        if (y < 0 || y >= height) continue;
        for (let x = rect.x; x < rect.x + rect.w; x++) {
            if (x < 0 || x >= width) continue;
            callback(y * width + x);
        }
    }
}

/**
 * The pixels next to every texture pixel on the surface, stored compactly: the neighbours of pixel `i` are
 * `data[offsets[i]]` up to, not including, `data[offsets[i + 1]]`.
 */
export interface SurfaceNeighbours {
    offsets: Int32Array;
    data: Int32Array;
}

class IntList {

    private items = new Int32Array(1024);
    private used = 0;

    get length(): number {
        return this.used;
    }

    push(value: number) {
        if (this.used === this.items.length) {
            const bigger = new Int32Array(this.items.length * 2);
            bigger.set(this.items);
            this.items = bigger;
        }
        this.items[this.used++] = value;
    }

    at(index: number): number {
        return this.items[index]!;
    }
}

const neighbourCache = new WeakMap<SkinLayout, SurfaceNeighbours>();

/**
 * Lists for every texture pixel the pixels next to it on the 3D surface, also across the edges of faces. Pixels
 * outside the model get their neighbours on the texture. Used by the fill tool and the magic wand, cached per layout.
 */
export function surfaceNeighbours(layout: SkinLayout): SurfaceNeighbours {
    const cached = neighbourCache.get(layout);
    if (cached) return cached;
    const width = layout.width;
    const count = width * layout.height;
    const centers = layout.texelCenter;
    const limit = 1.02 / (layout.scale * layout.scale);
    const from = new IntList();
    const to = new IntList();
    const link = (a: number, b: number) => {
        from.push(a);
        to.push(b);
        from.push(b);
        to.push(a);
    };
    for (const box of layout.boxes) {
        const ring: number[] = [];
        const ringFace: number[] = [];
        box.faces.forEach((face, faceIndex) => {
            const owner = box.id * 6 + faceIndex;
            const rect = face.rect;
            for (let t = 0; t < rect.h; t++) {
                for (let s = 0; s < rect.w; s++) {
                    const index = (rect.y + t) * width + rect.x + s;
                    if (layout.pixelFace[index] !== owner) continue;
                    if (s + 1 < rect.w && layout.pixelFace[index + 1] === owner) link(index, index + 1);
                    if (t + 1 < rect.h && layout.pixelFace[index + width] === owner) link(index, index + width);
                    if (s === 0 || t === 0 || s === rect.w - 1 || t === rect.h - 1) {
                        ring.push(index);
                        ringFace.push(faceIndex);
                    }
                }
            }
        });
        for (let a = 0; a < ring.length; a++) {
            const i = ring[a]!;
            for (let b = a + 1; b < ring.length; b++) {
                if (ringFace[a] === ringFace[b]) continue;
                const j = ring[b]!;
                const dx = centers[i * 3]! - centers[j * 3]!, dy = centers[i * 3 + 1]! - centers[j * 3 + 1]!, dz = centers[i * 3 + 2]! - centers[j * 3 + 2]!;
                if (dx * dx + dy * dy + dz * dz <= limit) link(i, j);
            }
        }
    }
    for (let i = 0; i < count; i++) {
        if (layout.pixelBox[i] !== -1) continue;
        const x = i % width, y = Math.floor(i / width);
        if (x > 0) {
            from.push(i);
            to.push(i - 1);
        }
        if (x < width - 1) {
            from.push(i);
            to.push(i + 1);
        }
        if (y > 0) {
            from.push(i);
            to.push(i - width);
        }
        if (y < layout.height - 1) {
            from.push(i);
            to.push(i + width);
        }
    }
    const offsets = new Int32Array(count + 1);
    for (let e = 0; e < from.length; e++) offsets[from.at(e) + 1]!++;
    for (let i = 0; i < count; i++) offsets[i + 1] = offsets[i + 1]! + offsets[i]!;
    const data = new Int32Array(from.length);
    const fill = offsets.slice(0, count);
    for (let e = 0; e < from.length; e++) data[fill[from.at(e)]!++] = to.at(e);
    const result: SurfaceNeighbours = {offsets, data};
    neighbourCache.set(layout, result);
    return result;
}

/**
 * @returns the table from storage coordinates of a layer target to texture pixels, `null` for `atlas`, which needs
 * none
 */
export function destTable(layout: SkinLayout, target: LayerTarget): Int32Array | null {
    if (target === 'base') return layout.destBase;
    if (target === 'overlay') return layout.destOverlay;
    return null;
}

/**
 * Converts a texture pixel into the storage coordinate of a layer target.
 *
 * @returns the storage index, -1 if the layer can't paint that pixel
 */
export function atlasToStorage(layout: SkinLayout, target: LayerTarget, index: number): number {
    if (index < 0 || index >= layout.width * layout.height) return -1;
    if (target === 'atlas') return index;
    const kind = layout.pixelKind[index];
    if (target === 'base') return kind === 1 ? index : -1;
    if (kind !== 2) return -1;
    const part = layout.pixelPart[index]!;
    const offset = part >= 0 ? layout.overlayOffset[PART_IDS[part]!] : null;
    if (offset === null || offset === undefined) return -1;
    const storage = index - offset;
    return layout.destOverlay[storage] === index ? storage : -1;
}

/**
 * @returns the face a texture pixel belongs to, `null` for pixels outside the model
 */
export function faceOfPixel(layout: SkinLayout, index: number): FaceDef | null {
    const id = layout.pixelFace[index] ?? -1;
    if (id < 0) return null;
    return layout.boxes[Math.floor(id / 6)]?.faces[id % 6] ?? null;
}

/**
 * @returns a bit mask of the parts, bit `i` stands for `PART_IDS[i]`
 */
export function partMask(parts: Iterable<PartId>): number {
    let mask = 0;
    for (const part of parts) mask |= 1 << PART_IDS.indexOf(part);
    return mask;
}
