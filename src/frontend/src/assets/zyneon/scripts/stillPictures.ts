import {pictureDataUrl} from "./content";

/**
 * Keeps animated pictures (GIF, animated WebP and APNG) on their first frame while "reduce motion" is on. Pictures run
 * while the mouse is over them. Works on every `<img>` of the page without changes to the components: the picture is
 * swapped for a still copy of its first frame and back on hover.
 */

/** The still first frames by picture address, `null` for pictures that don't move. */
const stills = new Map<string, Promise<string | null>>();

/** `true` while animated pictures are kept still. */
let active = false;

/** `true` once the listeners are on the document. */
let listening = false;

/**
 * @param data a picture as a `data:` URL
 * @returns the bytes of the picture, at most the first `limit` bytes
 */
function bytesOf(data: string, limit: number = Number.MAX_SAFE_INTEGER): Uint8Array {
    const comma = data.indexOf(",");
    if (comma < 0 || !data.slice(0, comma).includes(";base64")) return new Uint8Array();
    const encoded = data.slice(comma + 1);
    const binary = atob(encoded.slice(0, Math.min(encoded.length, Math.ceil(limit / 3) * 4)));
    const bytes = new Uint8Array(binary.length);
    for (let index = 0; index < binary.length; index++) bytes[index] = binary.charCodeAt(index);
    return bytes;
}

/**
 * @param bytes the bytes of a picture
 * @param text  four ASCII letters
 * @param from  where to start looking
 * @returns where the letters are, `-1` if they aren't
 */
function find(bytes: Uint8Array, text: string, from: number = 0): number {
    const codes = Array.from(text, letter => letter.charCodeAt(0));
    outer: for (let index = from; index <= bytes.length - codes.length; index++) {
        for (let offset = 0; offset < codes.length; offset++) {
            if (bytes[index + offset] !== codes[offset]) continue outer;
        }
        return index;
    }
    return -1;
}

/**
 * @param data a picture as a `data:` URL
 * @returns `true` if it has more than one frame: a GIF with several frames, an animated WebP or an APNG
 */
export function isAnimated(data: string): boolean {
    const head = bytesOf(data, 64);
    const ascii = String.fromCharCode(...head.slice(0, 12));
    if (ascii.startsWith("GIF8")) {
        const bytes = bytesOf(data);
        let frames = 0;
        for (let index = 0; index < bytes.length - 2; index++) {
            if (bytes[index] === 0x21 && bytes[index + 1] === 0xF9 && bytes[index + 2] === 0x04 && ++frames > 1) return true;
        }
        return false;
    }
    if (ascii.startsWith("RIFF") && ascii.slice(8, 12) === "WEBP") {
        return String.fromCharCode(...head.slice(12, 16)) === "VP8X" && (head[20] & 0x02) !== 0;
    }
    if (head[0] === 0x89 && ascii.slice(1, 4) === "PNG") {
        const bytes = bytesOf(data);
        const animation = find(bytes, "acTL");
        const image = find(bytes, "IDAT");
        return animation >= 0 && (image < 0 || animation < image);
    }
    return false;
}

/**
 * @param src the address of a picture
 * @returns its first frame as a PNG `data:` URL, `null` if it doesn't move or can't be loaded
 */
function stillOf(src: string): Promise<string | null> {
    let still = stills.get(src);
    if (!still) {
        still = (async () => {
            const data = await pictureDataUrl(src);
            if (!data || !isAnimated(data)) return null;
            const picture = new Image();
            picture.src = data;
            await picture.decode();
            const canvas = document.createElement("canvas");
            canvas.width = picture.naturalWidth;
            canvas.height = picture.naturalHeight;
            canvas.getContext("2d")?.drawImage(picture, 0, 0);
            return canvas.toDataURL("image/png");
        })().catch((): null => null);
        stills.set(src, still);
    }
    return still;
}

/**
 * Swaps a picture for its still first frame if it moves.
 *
 * @param picture the picture
 */
async function hold(picture: HTMLImageElement): Promise<void> {
    const src = picture.getAttribute("src");
    if (!active || !src || picture.srcset || src === picture.dataset.zynStill) return;
    if (src === picture.dataset.zynMoving && picture.matches(":hover")) return;
    const still = await stillOf(src);
    if (!still || !active || picture.getAttribute("src") !== src) return;
    picture.dataset.zynMoving = src;
    picture.dataset.zynStill = still;
    if (!picture.matches(":hover")) picture.src = still;
}

/**
 * @param event a picture loaded
 */
function onLoad(event: Event): void {
    if (event.target instanceof HTMLImageElement) void hold(event.target);
}

/**
 * @param event the mouse came over an element
 */
function onEnter(event: Event): void {
    const picture = event.target;
    if (!(picture instanceof HTMLImageElement) || !picture.dataset.zynMoving) return;
    if (picture.getAttribute("src") === picture.dataset.zynStill) picture.src = picture.dataset.zynMoving;
}

/**
 * @param event the mouse left an element
 */
function onLeave(event: Event): void {
    const picture = event.target;
    if (!active || !(picture instanceof HTMLImageElement) || !picture.dataset.zynStill) return;
    if (picture.getAttribute("src") === picture.dataset.zynMoving) picture.src = picture.dataset.zynStill;
}

/**
 * Switches still pictures on or off. On holds every animated picture of the page and the ones that load later, off
 * lets them all run again.
 *
 * @param on `true` to keep animated pictures still
 */
export function setStillPictures(on: boolean): void {
    if (typeof document === "undefined" || on === active) return;
    active = on;
    if (on && !listening) {
        listening = true;
        document.addEventListener("load", onLoad, true);
        document.addEventListener("mouseover", onEnter, true);
        document.addEventListener("mouseout", onLeave, true);
    }
    for (const picture of Array.from(document.images)) {
        if (on) {
            if (picture.complete) void hold(picture);
        } else if (picture.dataset.zynMoving) {
            if (picture.getAttribute("src") === picture.dataset.zynStill) picture.src = picture.dataset.zynMoving;
            delete picture.dataset.zynMoving;
            delete picture.dataset.zynStill;
        }
    }
}
