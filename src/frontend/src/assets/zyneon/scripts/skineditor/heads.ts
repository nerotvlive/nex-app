import {ref} from "vue";
import {ipcInvoke} from "../api.ts";
import {getApiStatus} from "../shared.ts";
import {loadSkinPreview} from "./preview.ts";

/** The skin every face and head falls back to: Mark Mann, the own skin of NEX App. */
export const FALLBACK_SKIN = '/assets/zyneon/img/skins/Mark Mann (Classic).nexskin';

/** Who to show: a profile id (preferred) or a player name. */
export interface PlayerRef {
    uuid?: string | null;
    username?: string | null;
}

const textures = new Map<string, Promise<HTMLCanvasElement>>();
let fallback: Promise<HTMLCanvasElement> | null = null;

/** Changes whenever a player texture was forgotten, so faces and heads load it again. */
export const playerTextureRevision = ref(0);

/**
 * Forgets the loaded texture of a player, for example after the player changed the skin through the app. Faces and
 * heads of that player load it again.
 *
 * @param player the profile id or name
 */
export function forgetPlayerTexture(player: PlayerRef) {
    const key = playerKey(player);
    if (key) textures.delete(key);
    if (player.username) {
        const name = playerKey({username: player.username});
        if (name) textures.delete(name);
    }
    playerTextureRevision.value++;
}

async function textureCanvas(source: string | Uint8Array): Promise<HTMLCanvasElement> {
    const preview = await loadSkinPreview(source);
    const canvas = document.createElement('canvas');
    canvas.width = preview.layout.width;
    canvas.height = preview.layout.height;
    canvas.getContext('2d')!.putImageData(new ImageData(new Uint8ClampedArray(preview.composite), canvas.width, canvas.height), 0, 0);
    return canvas;
}

function fallbackTexture(): Promise<HTMLCanvasElement> {
    fallback ??= textureCanvas(FALLBACK_SKIN);
    return fallback;
}

function playerKey(player: PlayerRef): string | null {
    const uuid = player.uuid?.replace(/-/g, '').toLowerCase();
    if (uuid && /^[0-9a-f]{32}$/.test(uuid)) return 'uuid=' + uuid;
    const name = player.username?.trim();
    if (name && /^[A-Za-z0-9_]{1,16}$/.test(name)) return 'username=' + encodeURIComponent(name);
    return null;
}

async function loadPlayerTexture(key: string): Promise<HTMLCanvasElement> {
    const result = await ipcInvoke<{ png: string }>('skins.texture', Object.fromEntries(new URLSearchParams(key)));
    const bytes = Uint8Array.from(atob(result.png), character => character.charCodeAt(0));
    return textureCanvas(bytes);
}

/**
 * Loads the skin texture of a player through the app, which asks Mojang itself. Falls back to {@link FALLBACK_SKIN}
 * without the app, for unknown players and on errors.
 *
 * @param player the profile id or name
 * @returns the texture as canvas
 */
export function playerTexture(player: PlayerRef): Promise<HTMLCanvasElement> {
    const key = playerKey(player);
    if (!key || getApiStatus().version.build === 'web-static') return fallbackTexture();
    let texture = textures.get(key);
    if (!texture) {
        texture = loadPlayerTexture(key).catch(() => {
            textures.delete(key);
            return fallbackTexture();
        });
        textures.set(key, texture);
    }
    return texture;
}

function createCanvas(size: number): [HTMLCanvasElement, CanvasRenderingContext2D] {
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = Math.max(1, Math.round(size));
    const context = canvas.getContext('2d')!;
    context.imageSmoothingEnabled = false;
    return [canvas, context];
}

/**
 * Puts a soft shadow under a drawn head. The shadow follows the opaque parts only: pixels of the hat layer that are
 * mostly transparent cast none, so it doesn't show through them where the hat sticks out of the head.
 */
function addShadow(head: HTMLCanvasElement): HTMLCanvasElement {
    const width = head.width, height = head.height;
    const mask = document.createElement('canvas');
    mask.width = width;
    mask.height = height;
    const maskContext = mask.getContext('2d')!;
    maskContext.drawImage(head, 0, 0);
    const pixels = maskContext.getImageData(0, 0, width, height);
    for (let i = 3; i < pixels.data.length; i += 4) pixels.data[i] = pixels.data[i] >= 128 ? 255 : 0;
    maskContext.putImageData(pixels, 0, 0);
    const [result, context] = createCanvas(width);
    context.shadowColor = 'rgba(0, 0, 0, 0.45)';
    context.shadowBlur = width * 0.06;
    context.shadowOffsetX = width * 2;
    context.shadowOffsetY = width * 0.035;
    context.drawImage(mask, -width * 2, 0);
    context.shadowColor = 'transparent';
    context.drawImage(head, 0, 0);
    return result;
}

const SHADOW_MARGIN = 0.1;

/**
 * Draws the face of a skin: the front of the head with the hat layer on top.
 *
 * @param texture the skin texture
 * @param size the width and height in pixels
 * @param shadow `true` for a soft shadow under the face, the face then gets a bit smaller to make room for it
 * @returns the face as PNG data URL
 */
export function renderFace(texture: HTMLCanvasElement, size: number, shadow: boolean = false): string {
    const [canvas, context] = createCanvas(size);
    const margin = shadow ? Math.round(canvas.width * SHADOW_MARGIN) : 0;
    const inner = canvas.width - 2 * margin;
    const top = margin - Math.round(margin * 0.3);
    context.imageSmoothingEnabled = textureScale(texture) > 1;
    context.drawImage(faceImage(texture, 8, 8, 0), margin, top, inner, inner);
    context.drawImage(faceImage(texture, 40, 8, 0), margin, top, inner, inner);
    return (shadow ? addShadow(canvas) : canvas).toDataURL('image/png');
}

type Vector3 = [number, number, number];

interface CubeFace {
    sx: number;
    sy: number;
    origin: Vector3;
    u: Vector3;
    v: Vector3;
    normal: Vector3;
}

const PITCH = Math.PI / 6;
const SEAM = 0.03;
const LIGHT: Vector3 = (() => {
    const light: Vector3 = [-0.4, 1, 0.7];
    const length = Math.hypot(...light);
    return [light[0] / length, light[1] / length, light[2] / length];
})();

/** The visible faces of the head, x points to the left of the character, y up, z out of the face. */
const HEAD_FACES: CubeFace[] = [
    {sx: 8, sy: 0, origin: [-4, 4, -4], u: [1, 0, 0], v: [0, 0, 1], normal: [0, 1, 0]},
    {sx: 8, sy: 8, origin: [-4, 4, 4], u: [1, 0, 0], v: [0, -1, 0], normal: [0, 0, 1]},
    {sx: 0, sy: 8, origin: [-4, 4, -4], u: [0, 0, 1], v: [0, -1, 0], normal: [-1, 0, 0]},
    {sx: 16, sy: 8, origin: [4, 4, 4], u: [0, 0, -1], v: [0, -1, 0], normal: [1, 0, 0]},
    {sx: 24, sy: 8, origin: [4, 4, -4], u: [-1, 0, 0], v: [0, -1, 0], normal: [0, 0, -1]}
];

function rotate(vector: Vector3, yaw: number): Vector3 {
    const [x, y, z] = vector;
    return [x * Math.cos(yaw) + z * Math.sin(yaw), y, -x * Math.sin(yaw) + z * Math.cos(yaw)];
}

function project(vector: Vector3, yaw: number): [number, number] {
    const [x, y, z] = rotate(vector, yaw);
    return [x, -y * Math.cos(PITCH) + z * Math.sin(PITCH)];
}

/**
 * Copies one 8x8 face out of the texture and shades it. Drawing the isolated face instead of a part of the texture
 * keeps the transformed drawing from picking up neighbouring texels, which showed as a 1 px edge around the hat.
 */
function faceImage(texture: HTMLCanvasElement, sx: number, sy: number, shade: number): HTMLCanvasElement {
    const k = textureScale(texture);
    const size = 8 * k;
    const face = document.createElement('canvas');
    face.width = face.height = size;
    const context = face.getContext('2d')!;
    context.drawImage(texture, sx * k, sy * k, size, size, 0, 0, size, size);
    if (shade > 0.01) {
        context.globalCompositeOperation = 'source-atop';
        context.fillStyle = `rgba(0, 0, 0, ${shade})`;
        context.fillRect(0, 0, size, size);
    }
    return face;
}

/**
 * @returns how many texture pixels a model pixel has: 1 for a 64 pixel wide skin, 2 for 128 pixels and so on
 */
function textureScale(texture: HTMLCanvasElement): number {
    return Math.max(1, Math.round(texture.width / 64));
}

function drawCube(context: CanvasRenderingContext2D, texture: HTMLCanvasElement, yaw: number, scale: number, center: [number, number], grow: number, offsetX: number) {
    for (const face of HEAD_FACES) {
        const normal = rotate(face.normal, yaw);
        if (normal[2] * Math.cos(PITCH) + normal[1] * Math.sin(PITCH) <= 1e-6) continue;
        const light = Math.max(0, normal[0] * LIGHT[0] + normal[1] * LIGHT[1] + normal[2] * LIGHT[2]);
        const image = faceImage(texture, face.sx + offsetX, face.sy, Math.min(0.45, (1 - light) * 0.45));
        const [ox, oy] = project([face.origin[0] * grow, face.origin[1] * grow, face.origin[2] * grow], yaw);
        const [ux, uy] = project(face.u, yaw);
        const [vx, vy] = project(face.v, yaw);
        const k = scale * grow;
        context.setTransform(ux * k, uy * k, vx * k, vy * k, center[0] + ox * scale, center[1] + oy * scale);
        context.drawImage(image, -SEAM, -SEAM, 8 + 2 * SEAM, 8 + 2 * SEAM);
    }
    context.setTransform(1, 0, 0, 1, 0, 0);
}

/**
 * Draws the head of a skin as small 3D block with the hat layer around it.
 *
 * @param texture the skin texture
 * @param size the width and height in pixels
 * @param rotation the turn of the head in degrees: 45 looks to the right, -45 to the left, 0 straight ahead
 * @param shadow `true` for a soft shadow under the head, the head then gets a bit smaller to make room for it
 * @returns the head as PNG data URL
 */
export function renderSkull(texture: HTMLCanvasElement, size: number, rotation: number = 45, shadow: boolean = false): string {
    const [canvas, context] = createCanvas(size);
    context.imageSmoothingEnabled = textureScale(texture) > 1;
    const yaw = rotation * Math.PI / 180;
    const corners: [number, number][] = [];
    for (const x of [-4.5, 4.5]) for (const y of [-4.5, 4.5]) for (const z of [-4.5, 4.5]) corners.push(project([x, y, z], yaw));
    const minX = Math.min(...corners.map(c => c[0])), maxX = Math.max(...corners.map(c => c[0]));
    const minY = Math.min(...corners.map(c => c[1])), maxY = Math.max(...corners.map(c => c[1]));
    const scale = canvas.width * (shadow ? 0.96 - 2 * SHADOW_MARGIN : 0.96) / Math.max(maxX - minX, maxY - minY);
    const lift = shadow ? canvas.height * SHADOW_MARGIN * 0.3 : 0;
    const center: [number, number] = [canvas.width / 2 - (minX + maxX) / 2 * scale, canvas.height / 2 - (minY + maxY) / 2 * scale - lift];
    drawCube(context, texture, yaw, scale, center, 1, 0);
    const hat = document.createElement('canvas');
    hat.width = canvas.width;
    hat.height = canvas.height;
    const hatContext = hat.getContext('2d')!;
    hatContext.imageSmoothingEnabled = textureScale(texture) > 1;
    drawCube(hatContext, texture, yaw, scale, center, 1.125, 32);
    context.drawImage(hat, 0, 0);
    return (shadow ? addShadow(canvas) : canvas).toDataURL('image/png');
}
