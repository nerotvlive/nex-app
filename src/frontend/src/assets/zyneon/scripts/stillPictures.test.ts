import {describe, expect, it} from "vitest";
import {isAnimated} from "./stillPictures";

/**
 * @param bytes the bytes of a picture
 * @param type  its media type
 * @returns the picture as a `data:` URL
 */
const dataUrl = (bytes: number[], type: string): string => `data:${type};base64,` + btoa(String.fromCharCode(...bytes));

const ascii = (text: string): number[] => Array.from(text, letter => letter.charCodeAt(0));
const frame = [0x21, 0xF9, 0x04, 0, 0, 0, 0, 0, 0x2C];

describe("isAnimated", () => {
    it("tells GIFs with one and with several frames apart", () => {
        expect(isAnimated(dataUrl([...ascii("GIF89a"), ...frame], "image/gif"))).toBe(false);
        expect(isAnimated(dataUrl([...ascii("GIF89a"), ...frame, ...frame], "image/gif"))).toBe(true);
    });

    it("reads the animation flag of a WebP", () => {
        const webp = (flags: number) => [...ascii("RIFF"), 0, 0, 0, 0, ...ascii("WEBPVP8X"), 10, 0, 0, 0, flags, 0, 0, 0];
        expect(isAnimated(dataUrl(webp(0x02), "image/webp"))).toBe(true);
        expect(isAnimated(dataUrl(webp(0x10), "image/webp"))).toBe(false);
    });

    it("finds the animation chunk of an APNG before the image data", () => {
        const png = [0x89, ...ascii("PNG"), 0x0D, 0x0A, 0x1A, 0x0A];
        expect(isAnimated(dataUrl([...png, ...ascii("acTL"), 0, ...ascii("IDAT")], "image/png"))).toBe(true);
        expect(isAnimated(dataUrl([...png, ...ascii("IDAT")], "image/png"))).toBe(false);
    });
});
