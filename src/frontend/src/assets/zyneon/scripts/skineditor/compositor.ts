import type {BlendMode} from "./types.ts";
import type {LayerNode, PixelLayer, SkinDocument} from "./document.ts";
import {atlasToStorage, destTable, type SkinLayout} from "./layout.ts";
import type {Rect} from "./types.ts";

/** A visible layer with its resulting opacity, after resolving groups. */
export interface FlatLayer {
    layer: PixelLayer;
    opacity: number;
    clipped: boolean;
}

/**
 * Lists the visible layers of a layer tree from bottom to top, groups resolved and their opacity multiplied in.
 * Clipped layers whose base layer is hidden are left out.
 */
export function flattenVisible(nodes: LayerNode[], opacity: number = 1, out: FlatLayer[] = []): FlatLayer[] {
    let baseVisible = false;
    for (let i = nodes.length - 1; i >= 0; i--) {
        const node = nodes[i]!;
        const clipped = node.kind === 'layer' && node.clip;
        const visible = node.visible && node.opacity > 0;
        if (!clipped) baseVisible = visible;
        if (!visible || (clipped && !baseVisible)) continue;
        const effective = opacity * node.opacity;
        if (node.kind === 'group') flattenVisible(node.children, effective, out);
        else out.push({layer: node, opacity: effective, clipped});
    }
    return out;
}

function layerAlpha(layer: PixelLayer, opacity: number, layout: SkinLayout): Float32Array {
    const count = layout.width * layout.height;
    const alpha = new Float32Array(count);
    const dest = destTable(layout, layer.target);
    for (let i = 0; i < count; i++) {
        const value = layer.pixels[i * 4 + 3]!;
        if (value === 0) continue;
        const j = dest ? dest[i]! : i;
        if (j >= 0) alpha[j] = value / 255 * opacity;
    }
    return alpha;
}

function blendChannel(mode: BlendMode, backdrop: number, source: number): number {
    switch (mode) {
        case 'multiply':
            return backdrop * source;
        case 'screen':
            return backdrop + source - backdrop * source;
        case 'overlay':
            return backdrop <= 0.5 ? 2 * backdrop * source : 1 - 2 * (1 - backdrop) * (1 - source);
        case 'darken':
            return Math.min(backdrop, source);
        case 'lighten':
            return Math.max(backdrop, source);
        case 'add':
            return Math.min(1, backdrop + source);
        default:
            return source;
    }
}

/**
 * Blends a layer onto an accumulated image (straight colours, floats from 0 to 1) with its blend mode.
 *
 * @param mask an optional alpha mask (for clipped layers)
 */
export function blendLayerInto(accumulator: Float32Array, layer: PixelLayer, opacity: number, layout: SkinLayout, mask: Float32Array | null = null) {
    const src = layer.pixels;
    const dest = destTable(layout, layer.target);
    const count = layout.width * layout.height;
    const mode = layer.blend;
    for (let i = 0; i < count; i++) {
        let sourceAlpha = src[i * 4 + 3]! / 255 * opacity;
        if (sourceAlpha <= 0) continue;
        const j = dest ? dest[i]! : i;
        if (j < 0) continue;
        if (mask) {
            sourceAlpha *= mask[j]!;
            if (sourceAlpha <= 0) continue;
        }
        blendPixel(accumulator, j * 4, src, i * 4, sourceAlpha, mode);
    }
}

function blendPixel(accumulator: Float32Array, o: number, src: Uint8ClampedArray, s: number, sourceAlpha: number, mode: BlendMode) {
    const backdropAlpha = accumulator[o + 3]!;
    const outAlpha = sourceAlpha + backdropAlpha * (1 - sourceAlpha);
    for (let c = 0; c < 3; c++) {
        const sc = src[s + c]! / 255;
        const bc = accumulator[o + c]!;
        const mixed = mode === 'normal' ? sc : (1 - backdropAlpha) * sc + backdropAlpha * blendChannel(mode, bc, sc);
        const premultiplied = sourceAlpha * mixed + backdropAlpha * bc * (1 - sourceAlpha);
        accumulator[o + c] = outAlpha > 0 ? premultiplied / outAlpha : 0;
    }
    accumulator[o + 3] = outAlpha;
}

function blendLayerRegion(accumulator: Float32Array, layer: PixelLayer, opacity: number, layout: SkinLayout, region: Rect, mask: Float32Array | null) {
    const src = layer.pixels;
    for (let ry = 0; ry < region.h; ry++) {
        for (let rx = 0; rx < region.w; rx++) {
            const i = atlasToStorage(layout, layer.target, (region.y + ry) * layout.width + region.x + rx);
            if (i < 0) continue;
            let sourceAlpha = src[i * 4 + 3]! / 255 * opacity;
            if (sourceAlpha <= 0) continue;
            const r = ry * region.w + rx;
            if (mask) {
                sourceAlpha *= mask[r]!;
                if (sourceAlpha <= 0) continue;
            }
            blendPixel(accumulator, r * 4, src, i * 4, sourceAlpha, layer.blend);
        }
    }
}

function layerAlphaRegion(layer: PixelLayer, opacity: number, layout: SkinLayout, region: Rect): Float32Array {
    const alpha = new Float32Array(region.w * region.h);
    for (let ry = 0; ry < region.h; ry++) {
        for (let rx = 0; rx < region.w; rx++) {
            const i = atlasToStorage(layout, layer.target, (region.y + ry) * layout.width + region.x + rx);
            if (i < 0) continue;
            const value = layer.pixels[i * 4 + 3]!;
            if (value !== 0) alpha[ry * region.w + rx] = value / 255 * opacity;
        }
    }
    return alpha;
}

/**
 * Like {@link compositeDocument}, but only renders a rectangle of the texture into `out`, the rest stays as it is.
 *
 * @param out the buffer of the whole texture
 * @param region the rectangle to render, inside the texture
 */
export function compositeRegion(doc: SkinDocument, layout: SkinLayout, out: Uint8ClampedArray, region: Rect, layers?: FlatLayer[]) {
    const accumulator = new Float32Array(region.w * region.h * 4);
    const flat = layers ?? flattenVisible(doc.layers);
    let clipMask: Float32Array | null = null;
    for (let n = 0; n < flat.length; n++) {
        const entry = flat[n]!;
        if (!entry.clipped) clipMask = null;
        else if (!clipMask) continue;
        blendLayerRegion(accumulator, entry.layer, entry.opacity, layout, region, entry.clipped ? clipMask : null);
        if (!entry.clipped && flat[n + 1]?.clipped) clipMask = layerAlphaRegion(entry.layer, entry.opacity, layout, region);
    }
    for (let ry = 0; ry < region.h; ry++) {
        const to = ((region.y + ry) * layout.width + region.x) * 4;
        const from = ry * region.w * 4;
        for (let k = 0; k < region.w * 4; k++) out[to + k] = accumulator[from + k]! * 255;
    }
}

/**
 * Renders the visible layers of a document into one texture.
 *
 * @param out a buffer to reuse
 * @param layers the result of {@link flattenVisible}, if already known
 * @returns the texture as RGBA
 */
export function compositeDocument(doc: SkinDocument, layout: SkinLayout, out?: Uint8ClampedArray, layers?: FlatLayer[]): Uint8ClampedArray {
    const count = layout.width * layout.height;
    const result = out && out.length === count * 4 ? out : new Uint8ClampedArray(count * 4);
    const accumulator = new Float32Array(count * 4);
    const flat = layers ?? flattenVisible(doc.layers);
    let clipMask: Float32Array | null = null;
    for (let i = 0; i < flat.length; i++) {
        const entry = flat[i]!;
        if (!entry.clipped) clipMask = null;
        else if (!clipMask) continue;
        blendLayerInto(accumulator, entry.layer, entry.opacity, layout, entry.clipped ? clipMask : null);
        if (!entry.clipped && flat[i + 1]?.clipped) clipMask = layerAlpha(entry.layer, entry.opacity, layout);
    }
    for (let i = 0; i < count * 4; i++) result[i] = accumulator[i]! * 255;
    return result;
}

/**
 * @returns the pixels of one layer placed on the texture, without blending
 */
export function renderLayerToAtlas(layer: PixelLayer, layout: SkinLayout, out?: Uint8ClampedArray): Uint8ClampedArray {
    const count = layout.width * layout.height;
    const result = out && out.length === count * 4 ? out : new Uint8ClampedArray(count * 4);
    result.fill(0);
    const dest = destTable(layout, layer.target);
    const src = new Uint32Array(layer.pixels.buffer, layer.pixels.byteOffset, count);
    const dst = new Uint32Array(result.buffer, result.byteOffset, count);
    for (let i = 0; i < count; i++) {
        if (src[i] === 0) continue;
        const j = dest ? dest[i]! : i;
        if (j >= 0) dst[j] = src[i]!;
    }
    return result;
}

/** Problems of a finished texture that Minecraft shows differently than the editor. */
export interface CompositeWarnings {
    transparentBasePixels: number;
}

/** Checks a finished texture for transparent pixels on the base layer, which Minecraft doesn't show transparent. */
export function analyzeComposite(composite: Uint8ClampedArray, layout: SkinLayout): CompositeWarnings {
    let transparentBasePixels = 0;
    const count = layout.width * layout.height;
    for (let i = 0; i < count; i++) {
        if (layout.pixelKind[i] === 1 && layout.pixelActive[i] === 1 && composite[i * 4 + 3]! < 255) transparentBasePixels++;
    }
    return {transparentBasePixels};
}
