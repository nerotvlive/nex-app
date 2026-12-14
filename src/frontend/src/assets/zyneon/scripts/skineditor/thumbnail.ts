import type {PartId} from "./types.ts";
import type {SkinLayout} from "./layout.ts";

/** Where the front face of each part goes in the 16×32 front view, in model pixels. */
const FRONT_LAYOUT: Record<PartId, [number, number]> = {
    head: [4, 0],
    body: [4, 8],
    rightArm: [4, 8],
    leftArm: [12, 8],
    rightLeg: [4, 20],
    leftLeg: [8, 20]
};

/**
 * Renders the front of a skin (base and overlay) as small flat image.
 *
 * @param maxScale the largest number of image pixels per model pixel, larger skins are scaled down smoothly
 * @returns the image as PNG data URL
 */
export function frontThumbnail(layout: SkinLayout, composite: Uint8ClampedArray, maxScale: number = 16): string {
    const k = layout.scale;
    const canvas = document.createElement('canvas');
    canvas.width = 16 * k;
    canvas.height = 32 * k;
    const context = canvas.getContext('2d')!;
    const image = context.createImageData(16 * k, 32 * k);
    for (const kind of ['base', 'overlay'] as const) {
        for (const box of layout.boxes) {
            if (box.kind !== kind) continue;
            const face = box.faces.find(entry => entry.dir === 'front');
            if (!face) continue;
            const [layoutX, layoutY] = FRONT_LAYOUT[box.part];
            const baseX = layoutX * k, baseY = layoutY * k;
            const left = box.part === 'rightArm' ? baseX - face.rect.w : baseX;
            const mirrored = layout.format === 'legacy' && (box.part === 'leftArm' || box.part === 'leftLeg');
            for (let y = 0; y < face.rect.h; y++) {
                for (let x = 0; x < face.rect.w; x++) {
                    const sourceX = face.rect.x + (mirrored ? face.rect.w - 1 - x : x);
                    const from = ((face.rect.y + y) * layout.width + sourceX) * 4;
                    const alpha = composite[from + 3]!;
                    if (alpha === 0) continue;
                    const to = ((baseY + y) * 16 * k + left + x) * 4;
                    const a = alpha / 255;
                    for (let channel = 0; channel < 3; channel++) image.data[to + channel] = composite[from + channel]! * a + image.data[to + channel]! * (1 - a);
                    image.data[to + 3] = Math.max(image.data[to + 3]!, alpha);
                }
            }
        }
    }
    context.putImageData(image, 0, 0);
    if (k <= maxScale) {
        return canvas.toDataURL('image/png');
    }
    const small = document.createElement('canvas');
    small.width = 16 * maxScale;
    small.height = 32 * maxScale;
    const smallContext = small.getContext('2d')!;
    smallContext.imageSmoothingEnabled = true;
    smallContext.imageSmoothingQuality = 'high';
    smallContext.drawImage(canvas, 0, 0, small.width, small.height);
    return small.toDataURL('image/png');
}
