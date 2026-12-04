/** The texture format: `modern` 64x64 with overlays for every part, `legacy` 64x32 with only the hat as overlay. */
export type SkinFormat = 'modern' | 'legacy';

/** The arm width: `classic` 4 pixels, `slim` 3 pixels. */
export type SkinModel = 'classic' | 'slim';

/** A body part of the player model. */
export type PartId = 'head' | 'body' | 'rightArm' | 'leftArm' | 'rightLeg' | 'leftLeg';

/** All body parts, the index is used in bit masks and pixel tables. */
export const PART_IDS: readonly PartId[] = ['head', 'body', 'rightArm', 'leftArm', 'rightLeg', 'leftLeg'];

/** The base layer of a part or its overlay (hat, jacket, sleeves, pants). */
export type SkinLayerKind = 'base' | 'overlay';

/**
 * Where an editor layer paints: on the base or the overlay of the parts (in base coordinates, mapped to the overlay
 * region of the texture), or freely on the whole texture (`atlas`).
 */
export type LayerTarget = 'base' | 'overlay' | 'atlas';

/** How a layer is combined with the layers below. */
export type BlendMode = 'normal' | 'multiply' | 'screen' | 'overlay' | 'darken' | 'lighten' | 'add';

/** All blend modes in the order the editor offers them. */
export const BLEND_MODES: readonly BlendMode[] = ['normal', 'multiply', 'screen', 'overlay', 'darken', 'lighten', 'add'];

/** A face of a box, seen from the player. */
export type FaceDir = 'top' | 'bottom' | 'right' | 'front' | 'left' | 'back';

/** A point or direction in model space. */
export type Vec3 = [number, number, number];

/** A rectangle on the texture in pixels. */
export interface Rect {
    x: number;
    y: number;
    w: number;
    h: number;
}

/**
 * An RGBA colour packed into one 32 bit number in the byte order of the platform, so pixel arrays can be read as
 * `Uint32Array`. Use the functions of `color.ts` to read and create it.
 */
export type PackedColor = number;
