import {PART_IDS, type Rect, type SkinFormat, type SkinLayerKind, type SkinModel, type Vec3} from "./types.ts";
import {createPixelLayer, type LayerNode, type PixelLayer, SkinDocument} from "./document.ts";
import {type BoxDef, detectSkinSize, type FaceDef, facePoint, faceTexel, findBox, findFaceByNormal, getLayout, type SkinLayout} from "./layout.ts";

/**
 * Moves pixels from one layout to another by matching the boxes and faces of the parts, for example from classic
 * to slim arms. Faces of different size are scaled. Pixels are copied from the nearest source pixel, only when the
 * target has a smaller scale (fewer pixels per model pixel) the source pixels under a target pixel are averaged.
 *
 * @param kinds which boxes to move: base, overlay or both
 */
export function resamplePixels(pixels: Uint8ClampedArray, kinds: SkinLayerKind[], from: SkinLayout, to: SkinLayout): Uint8ClampedArray {
    const out = new Uint8ClampedArray(to.width * to.height * 4);
    const src = new Uint32Array(pixels.buffer, pixels.byteOffset, from.width * from.height);
    const dst = new Uint32Array(out.buffer);
    const average = from.scale > to.scale;
    for (const box of to.boxes) {
        if (!kinds.includes(box.kind)) continue;
        const source = findBox(from.boxes, box.part, box.kind);
        if (!source) continue;
        for (const face of box.faces) {
            const sourceFace = findFaceByNormal(source, face.normal);
            if (!sourceFace) continue;
            for (let t = 0; t < face.rect.h; t++) {
                for (let s = 0; s < face.rect.w; s++) {
                    const p = facePoint(face, s + 0.5, t + 0.5);
                    const q = mapBetweenBoxes(p, box, source);
                    const [ss, st] = faceTexel(sourceFace, q);
                    const targetIndex = (face.rect.y + t) * to.width + face.rect.x + s;
                    if (average) {
                        const reach = footprint(face, s, t, box, source, sourceFace);
                        averageInto(pixels, from.width, sourceFace.rect, ss, st, reach[0], reach[1], out, targetIndex);
                        continue;
                    }
                    const sx = clampInt(Math.floor(ss), 0, sourceFace.rect.w - 1);
                    const sy = clampInt(Math.floor(st), 0, sourceFace.rect.h - 1);
                    const sourceIndex = (sourceFace.rect.y + sy) * from.width + sourceFace.rect.x + sx;
                    if (sourceIndex < src.length && targetIndex < dst.length) dst[targetIndex] = src[sourceIndex]!;
                }
            }
        }
    }
    return out;
}

/**
 * @returns how many source pixels a target pixel covers across and down on the source face
 */
function footprint(face: FaceDef, s: number, t: number, box: BoxDef, source: BoxDef, sourceFace: FaceDef): [number, number] {
    const left = faceTexel(sourceFace, mapBetweenBoxes(facePoint(face, s, t + 0.5), box, source));
    const right = faceTexel(sourceFace, mapBetweenBoxes(facePoint(face, s + 1, t + 0.5), box, source));
    const top = faceTexel(sourceFace, mapBetweenBoxes(facePoint(face, s + 0.5, t), box, source));
    const bottom = faceTexel(sourceFace, mapBetweenBoxes(facePoint(face, s + 0.5, t + 1), box, source));
    return [Math.abs(right[0] - left[0]), Math.abs(bottom[1] - top[1])];
}

/**
 * Writes the average colour of the source pixels around a point on a source face, weighted by how much of each pixel
 * lies under the target pixel. Transparent pixels count with their opacity, so colours do not bleed.
 */
function averageInto(pixels: Uint8ClampedArray, width: number, rect: Rect, centerX: number, centerY: number, reachX: number, reachY: number, out: Uint8ClampedArray, targetIndex: number) {
    const x0 = Math.max(0, centerX - reachX / 2), x1 = Math.min(rect.w, centerX + reachX / 2);
    const y0 = Math.max(0, centerY - reachY / 2), y1 = Math.min(rect.h, centerY + reachY / 2);
    let weight = 0, alpha = 0, red = 0, green = 0, blue = 0;
    for (let y = Math.floor(y0); y < Math.ceil(y1); y++) {
        const wy = Math.min(y + 1, y1) - Math.max(y, y0);
        if (wy <= 0) continue;
        for (let x = Math.floor(x0); x < Math.ceil(x1); x++) {
            const wx = Math.min(x + 1, x1) - Math.max(x, x0);
            if (wx <= 0) continue;
            const i = ((rect.y + y) * width + rect.x + x) * 4;
            const w = wx * wy;
            const a = pixels[i + 3]! / 255;
            weight += w;
            alpha += a * w;
            red += pixels[i]! * a * w;
            green += pixels[i + 1]! * a * w;
            blue += pixels[i + 2]! * a * w;
        }
    }
    if (weight === 0 || alpha === 0) return;
    const o = targetIndex * 4;
    out[o] = Math.round(red / alpha);
    out[o + 1] = Math.round(green / alpha);
    out[o + 2] = Math.round(blue / alpha);
    out[o + 3] = Math.round(alpha / weight * 255);
}

function mapBetweenBoxes(p: Vec3, from: BoxDef, to: BoxDef): Vec3 {
    const out: Vec3 = [0, 0, 0];
    for (let i = 0; i < 3; i++) {
        const n = (p[i]! - from.min[i]!) / from.size[i]!;
        out[i] = to.min[i]! + n * to.size[i]!;
    }
    return out;
}

function clampInt(value: number, min: number, max: number): number {
    return value < min ? min : value > max ? max : value;
}

/**
 * @returns the pixels of a layer moved from one layout to another
 */
export function convertLayer(layer: PixelLayer, from: SkinLayout, to: SkinLayout): Uint8ClampedArray {
    const kinds: SkinLayerKind[] = layer.target === 'atlas' ? ['base', 'overlay'] : ['base'];
    return resamplePixels(layer.pixels, kinds, from, to);
}

/**
 * Converts all layers of a document to another texture format, arm model and resolution.
 *
 * @param scale the new resolution as texels per model pixel, the current one if omitted
 */
export function convertDocument(doc: SkinDocument, format: SkinFormat, model: SkinModel, scale: number = doc.scale) {
    const from = getLayout(doc.format, doc.model, doc.scale);
    const to = getLayout(format, model, scale);
    const walk = (nodes: LayerNode[]) => {
        for (const node of nodes) {
            if (node.kind === 'group') walk(node.children);
            else node.pixels = convertLayer(node, from, to);
        }
    };
    walk(doc.layers);
    doc.format = format;
    doc.model = model;
    doc.scale = scale;
}

/** Splits a texture into the base pixels and the overlay pixels, both in base coordinates. */
export function splitAtlasPixels(pixels: Uint8ClampedArray, layout: SkinLayout): [Uint8ClampedArray, Uint8ClampedArray] {
    const count = layout.width * layout.height;
    const base = new Uint8ClampedArray(count * 4);
    const overlay = new Uint8ClampedArray(count * 4);
    const src = new Uint32Array(pixels.buffer, pixels.byteOffset, count);
    const baseView = new Uint32Array(base.buffer);
    const overlayView = new Uint32Array(overlay.buffer);
    for (let i = 0; i < count; i++) {
        if (layout.pixelKind[i] !== 1) continue;
        baseView[i] = src[i]!;
        const overlayIndex = layout.destOverlay[i]!;
        if (overlayIndex >= 0) overlayView[i] = src[overlayIndex]!;
    }
    return [base, overlay];
}

/**
 * Creates a document from a plain skin texture with one base and one overlay layer. Legacy skins with a fully opaque
 * hat get it removed, old Minecraft versions ignored it.
 */
export function documentFromImage(name: string, rgba: Uint8ClampedArray, format: SkinFormat, model: SkinModel, bodyName: string, outerName: string, scale: number = 1): SkinDocument {
    const layout = getLayout(format, model, scale);
    const [base, overlay] = splitAtlasPixels(rgba, layout);
    if (format === 'legacy') clearOpaqueLegacyHat(overlay, layout);
    const body = createPixelLayer(bodyName, 'base', layout.width, layout.height, base);
    const outer = createPixelLayer(outerName, 'overlay', layout.width, layout.height, overlay);
    return new SkinDocument(name, format, model, [outer, body], scale);
}

function clearOpaqueLegacyHat(overlay: Uint8ClampedArray, layout: SkinLayout) {
    const head = PART_IDS.indexOf('head');
    const count = layout.width * layout.height;
    let pixels = 0;
    for (let i = 0; i < count; i++) {
        if (layout.pixelPart[i] !== head || layout.pixelKind[i] !== 1 || layout.destOverlay[i]! < 0) continue;
        pixels++;
        if (overlay[i * 4 + 3]! < 128) return;
    }
    if (pixels === 0) return;
    for (let i = 0; i < count; i++) {
        if (layout.pixelPart[i] === head && layout.pixelKind[i] === 1) overlay.fill(0, i * 4, i * 4 + 4);
    }
}

/**
 * @returns `slim` if the arm area of a skin (64 px wide, or a multiple of that) that only classic arms use is fully
 * transparent
 */
export function detectModel(rgba: Uint8ClampedArray, width: number, height: number): 'classic' | 'slim' {
    const size = detectSkinSize(width, height);
    if (!size || height < 32 * size.scale) return 'classic';
    const k = size.scale;
    for (let y = 20 * k; y < 32 * k; y++) {
        for (let x = 54 * k; x < 56 * k; x++) {
            if (rgba[(y * width + x) * 4 + 3] !== 0) return 'classic';
        }
    }
    return 'slim';
}
