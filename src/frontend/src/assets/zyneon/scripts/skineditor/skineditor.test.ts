import {describe, expect, it} from "vitest";
import {atlasToStorage, detectSkinSize, getLayout, surfaceNeighbours} from "./layout.ts";
import {createPixelLayer, SkinDocument} from "./document.ts";
import {compositeDocument, compositeRegion} from "./compositor.ts";
import {decodePng, encodePng} from "./png.ts";
import {readNexSkin, writeNexSkin} from "./nexskin.ts";
import {convertDocument, detectModel, documentFromImage} from "./convert.ts";
import {fromHex, pack, shadeRamp, toHex, unpack} from "./color.ts";

const view = (pixels: Uint8ClampedArray) => new Uint32Array(pixels.buffer, pixels.byteOffset, pixels.length / 4);

describe('layout', () => {
    const layout = getLayout('modern', 'classic');

    it('uses every face pixel of a classic 64x64 skin', () => {
        let active = 0;
        for (let i = 0; i < layout.width * layout.height; i++) active += layout.pixelActive[i]!;
        // 1632 base + 1632 overlay pixels
        expect(active).toBe(3264);
    });

    it('has a symmetric mirror table', () => {
        for (let i = 0; i < layout.mirror.length; i++) {
            const mirrored = layout.mirror[i]!;
            if (mirrored >= 0) expect(layout.mirror[mirrored]).toBe(i);
        }
        // head front left column <-> right column
        expect(layout.mirror[8 * 64 + 8]).toBe(8 * 64 + 15);
        // right arm front (44,20) <-> left arm front (39,52)
        expect(layout.mirror[20 * 64 + 44]).toBe(52 * 64 + 39);
    });

    it('maps overlay pixels to the base storage of the same part', () => {
        expect(atlasToStorage(layout, 'overlay', 8 * 64 + 40)).toBe(8 * 64 + 8); // hat -> head
        expect(atlasToStorage(layout, 'overlay', 36 * 64 + 20)).toBe(20 * 64 + 20); // jacket -> body
        expect(atlasToStorage(layout, 'overlay', 52 * 64 + 52)).toBe(52 * 64 + 36); // left sleeve -> left arm
        expect(atlasToStorage(layout, 'overlay', 52 * 64 + 4)).toBe(52 * 64 + 20); // left pants -> left leg
        expect(atlasToStorage(layout, 'base', 8 * 64 + 40)).toBe(-1);
    });
});

describe('compositor', () => {
    it('renders overlay layers into the overlay region', () => {
        const doc = SkinDocument.createEmpty('test');
        const layer = doc.layers[0]!;
        if (layer.kind !== 'layer') throw new Error('expected a layer');
        layer.target = 'overlay';
        view(layer.pixels)[8 * 64 + 8] = pack(255, 0, 0);
        const composite = compositeDocument(doc, getLayout('modern', 'classic'));
        expect(composite[(8 * 64 + 40) * 4]).toBe(255);
        expect(composite[(8 * 64 + 8) * 4 + 3]).toBe(0);
    });

    it('supports blend modes', () => {
        const base = createPixelLayer('base', 'base', 64, 64);
        const multiply = createPixelLayer('multiply', 'base', 64, 64);
        multiply.blend = 'multiply';
        view(base.pixels)[9 * 64 + 9] = pack(200, 100, 50);
        view(multiply.pixels)[9 * 64 + 9] = pack(128, 128, 128);
        const composite = compositeDocument(new SkinDocument('x', 'modern', 'classic', [multiply, base]), getLayout('modern', 'classic'));
        expect(unpack(view(composite)[9 * 64 + 9]!)).toEqual({r: 100, g: 50, b: 25, a: 255});
    });
});

describe('files', () => {
    it('round trips PNGs losslessly, including semi transparent pixels', () => {
        const pixels = new Uint8ClampedArray(64 * 64 * 4);
        for (let i = 0; i < pixels.length; i++) pixels[i] = (i * 37) % 256;
        const decoded = decodePng(encodePng(pixels, 64, 64));
        expect(decoded.width).toBe(64);
        expect(Array.from(decoded.data)).toEqual(Array.from(pixels));
    });

    it('round trips .nexskin projects', () => {
        const base = createPixelLayer('base', 'base', 64, 64);
        view(base.pixels)[9 * 64 + 9] = pack(1, 2, 3);
        const overlay = createPixelLayer('overlay', 'overlay', 64, 64);
        overlay.blend = 'multiply';
        overlay.opacity = 0.5;
        const doc = new SkinDocument('Project', 'modern', 'slim', [overlay, base]);
        const loaded = readNexSkin(writeNexSkin(doc));
        expect(loaded.name).toBe('Project');
        expect(loaded.model).toBe('slim');
        expect(loaded.layers.map(layer => layer.name)).toEqual(['overlay', 'base']);
        const [loadedOverlay, loadedBase] = loaded.layers;
        expect(loadedOverlay?.kind === 'layer' && loadedOverlay.blend).toBe('multiply');
        expect(loadedOverlay?.opacity).toBe(0.5);
        expect(loadedBase?.kind === 'layer' && view(loadedBase.pixels)[9 * 64 + 9]).toBe(pack(1, 2, 3));
    });
});

describe('conversion', () => {
    it('converts 64x32 to 64x64 exactly like Minecraft', () => {
        const doc = new SkinDocument('legacy', 'legacy', 'classic', [createPixelLayer('atlas', 'atlas', 64, 32)]);
        const layer = doc.layers[0]!;
        if (layer.kind !== 'layer') throw new Error('expected a layer');
        for (let i = 0; i < 64 * 32; i++) layer.pixels.set([i & 255, (i >> 8) + 10, 77, 255], i * 4);
        const source = new Uint32Array(layer.pixels.buffer.slice(0));
        convertDocument(doc, 'modern', 'classic');
        const converted = doc.layers[0]!;
        if (converted.kind !== 'layer') throw new Error('expected a layer');
        const target = view(converted.pixels);
        // [sourceX, sourceY, offsetX, offsetY, width, height], every rect is mirrored horizontally
        const rects = [
            [4, 16, 16, 32, 4, 4], [8, 16, 16, 32, 4, 4], [0, 20, 24, 32, 4, 12], [4, 20, 16, 32, 4, 12], [8, 20, 8, 32, 4, 12], [12, 20, 16, 32, 4, 12],
            [44, 16, -8, 32, 4, 4], [48, 16, -8, 32, 4, 4], [40, 20, 0, 32, 4, 12], [44, 20, -8, 32, 4, 12], [48, 20, -16, 32, 4, 12], [52, 20, -8, 32, 4, 12]
        ];
        for (const [sx, sy, dx, dy, w, h] of rects) {
            for (let y = 0; y < h!; y++) {
                for (let x = 0; x < w!; x++) {
                    expect(target[(sy! + dy! + y) * 64 + sx! + dx! + (w! - 1 - x)]).toBe(source[(sy! + y) * 64 + sx! + x]);
                }
            }
        }
    });
});

describe('png import', () => {
    it('splits a skin into a -body and an -outer layer', () => {
        const rgba = new Uint8ClampedArray(64 * 64 * 4);
        view(rgba)[9 * 64 + 9] = pack(9, 9, 9); // head front
        view(rgba)[8 * 64 + 40] = pack(1, 2, 3); // hat front
        const doc = documentFromImage('steve', rgba, 'modern', 'classic', 'steve-body', 'steve-outer');
        const [outer, body] = doc.layers;
        if (outer?.kind !== 'layer' || body?.kind !== 'layer') throw new Error('expected layers');
        expect([outer.name, outer.target, body.name, body.target]).toEqual(['steve-outer', 'overlay', 'steve-body', 'base']);
        // the overlay is stored in base coordinates of the same part
        expect(view(outer.pixels)[8 * 64 + 8]).toBe(pack(1, 2, 3));
        expect(view(body.pixels)[9 * 64 + 9]).toBe(pack(9, 9, 9));
        expect(view(compositeDocument(doc, getLayout('modern', 'classic')))[8 * 64 + 40]).toBe(pack(1, 2, 3));
    });

    it('ignores a fully opaque hat of old 64x32 skins like Minecraft', () => {
        const rgba = new Uint8ClampedArray(64 * 32 * 4).fill(255);
        const doc = documentFromImage('old', rgba, 'legacy', 'classic', 'old-body', 'old-outer');
        const outer = doc.layers[0];
        if (outer?.kind !== 'layer') throw new Error('expected a layer');
        expect(view(outer.pixels).every(pixel => pixel === 0)).toBe(true);
    });
});

describe('colors', () => {
    it('parses and prints hex colors', () => {
        expect(toHex(fromHex('#3ab3da')!)).toBe('#3ab3da');
        expect(toHex(fromHex('#3ab3da80')!)).toBe('#3ab3da80');
        expect(fromHex('nope')).toBeNull();
    });

    it('creates a shade ramp around the color', () => {
        const color = pack(200, 60, 60);
        const ramp = shadeRamp(color, 7);
        expect(ramp).toHaveLength(7);
        expect(ramp[3]).toBe(color);
    });
});

describe('high resolution', () => {
    it('detects the format and scale from the size of a texture', () => {
        expect(detectSkinSize(64, 64)).toEqual({format: 'modern', scale: 1});
        expect(detectSkinSize(64, 32)).toEqual({format: 'legacy', scale: 1});
        expect(detectSkinSize(128, 128)).toEqual({format: 'modern', scale: 2});
        expect(detectSkinSize(256, 128)).toEqual({format: 'legacy', scale: 4});
        expect(detectSkinSize(1024, 1024)).toEqual({format: 'modern', scale: 16});
        expect(detectSkinSize(1088, 1088)).toBeNull();
        expect(detectSkinSize(100, 100)).toBeNull();
        expect(detectSkinSize(128, 100)).toBeNull();
    });

    it('scales the layout with the same face pixels per model pixel', () => {
        const one = getLayout('modern', 'classic');
        const two = getLayout('modern', 'classic', 2);
        expect([two.width, two.height, two.scale]).toEqual([128, 128, 2]);
        let active = 0;
        for (let i = 0; i < two.width * two.height; i++) active += two.pixelActive[i]!;
        expect(active).toBe(3264 * 4);
        for (let y = 0; y < one.height; y++) {
            for (let x = 0; x < one.width; x++) {
                const i = y * one.width + x;
                for (const [dx, dy] of [[0, 0], [1, 0], [0, 1], [1, 1]]) {
                    const j = (y * 2 + dy!) * two.width + x * 2 + dx!;
                    expect(two.pixelActive[j]).toBe(one.pixelActive[i]);
                    expect(two.pixelKind[j]).toBe(one.pixelKind[i]);
                    expect(two.pixelPart[j]).toBe(one.pixelPart[i]);
                }
            }
        }
    });

    it('keeps a symmetric mirror table at a higher scale', () => {
        const layout = getLayout('modern', 'slim', 4);
        for (let i = 0; i < layout.mirror.length; i++) {
            const mirrored = layout.mirror[i]!;
            if (mirrored >= 0) expect(layout.mirror[mirrored]).toBe(i);
        }
        // head front, left column <-> right column
        expect(layout.mirror[(8 * 4) * layout.width + 8 * 4]).toBe((8 * 4) * layout.width + 16 * 4 - 1);
    });

    it('maps overlay pixels to the base storage at a higher scale', () => {
        const layout = getLayout('modern', 'classic', 2);
        expect(atlasToStorage(layout, 'overlay', 16 * 128 + 80)).toBe(16 * 128 + 16); // hat -> head
        expect(atlasToStorage(layout, 'overlay', 72 * 128 + 40)).toBe(40 * 128 + 40); // jacket -> body
        expect(atlasToStorage(layout, 'base', 16 * 128 + 80)).toBe(-1);
    });

    it('finds the same neighbours across the edges of faces at every scale', () => {
        for (const scale of [1, 2, 4]) {
            const layout = getLayout('modern', 'classic', scale);
            const neighbours = surfaceNeighbours(layout);
            const of = (x: number, y: number) => {
                const list: number[] = [];
                const index = y * layout.width + x;
                for (let n = neighbours.offsets[index]!; n < neighbours.offsets[index + 1]!; n++) list.push(neighbours.data[n]!);
                return list;
            };
            // the last row of the top of the head touches the first row of the front, both ways
            const top = (8 * scale - 1) * layout.width + 12 * scale;
            const front = 8 * scale * layout.width + 12 * scale;
            expect(of(12 * scale, 8 * scale - 1)).toContain(front);
            expect(of(12 * scale, 8 * scale)).toContain(top);
            // neighbours inside a face are the four pixels around
            expect(of(11 * scale, 10 * scale)).toHaveLength(4);
        }
    });

    it('converts the resolution up and back down without losing a pixel', () => {
        for (const model of ['classic', 'slim'] as const) {
            const doc = SkinDocument.createEmpty('hd', 'modern', model, 'Layer');
            const layer = doc.layers[0]!;
            if (layer.kind !== 'layer') throw new Error('expected a layer');
            layer.target = 'atlas';
            const layout = getLayout('modern', model);
            for (let i = 0; i < layout.width * layout.height; i++) {
                if (layout.pixelActive[i]) layer.pixels.set([(i * 7) & 255, (i * 13) & 255, (i * 29) & 255, i % 5 === 0 ? 0 : 255], i * 4);
            }
            const before = new Uint8ClampedArray(layer.pixels);
            convertDocument(doc, 'modern', model, 4);
            expect([doc.width, doc.height, doc.scale]).toEqual([256, 256, 4]);
            expect(layer.pixels.length).toBe(256 * 256 * 4);
            convertDocument(doc, 'modern', model, 1);
            const after = view(layer.pixels);
            const reference = view(before);
            for (let i = 0; i < reference.length; i++) {
                if (!layout.pixelActive[i]) continue;
                if (unpack(reference[i]!).a === 0) expect(unpack(after[i]!).a).toBe(0);
                else expect(after[i]).toBe(reference[i]);
            }
        }
    });

    it('averages the pixels under a smaller pixel when the resolution drops', () => {
        const doc = SkinDocument.createEmpty('hd', 'modern', 'classic', 'Layer', 2);
        const layer = doc.layers[0]!;
        if (layer.kind !== 'layer') throw new Error('expected a layer');
        layer.target = 'atlas';
        const pixels = view(layer.pixels);
        // head front at scale 2 starts at (16, 16): one block of 2x2 with black, white, white, white
        pixels[16 * 128 + 16] = pack(0, 0, 0);
        pixels[16 * 128 + 17] = pack(255, 255, 255);
        pixels[17 * 128 + 16] = pack(255, 255, 255);
        pixels[17 * 128 + 17] = pack(255, 255, 255);
        convertDocument(doc, 'modern', 'classic', 1);
        const result = layer.pixels;
        const index = (8 * 64 + 8) * 4;
        expect(result[index]).toBe(191);
        expect(result[index + 3]).toBe(255);
    });

    it('converts the arm model at a higher scale like at the standard scale', () => {
        const doc = SkinDocument.createEmpty('hd', 'modern', 'classic', 'Layer', 2);
        const layer = doc.layers[0]!;
        if (layer.kind !== 'layer') throw new Error('expected a layer');
        layer.target = 'atlas';
        const pixels = view(layer.pixels);
        // right arm front starts at (44, 20) and is 4 model pixels wide: every model pixel gets its own colour
        for (let x = 0; x < 4; x++) {
            for (let dx = 0; dx < 2; dx++) pixels[40 * 128 + (44 + x) * 2 + dx] = pack(10 * (x + 1), 0, 0);
        }
        convertDocument(doc, 'modern', 'slim');
        const row = view(layer.pixels).slice(40 * 128 + 88, 40 * 128 + 88 + 6);
        expect(row.length).toBe(6);
        expect(unpack(row[0]!).r).toBe(10);
        expect(unpack(row[5]!).r).toBe(40);
        expect(doc.model).toBe('slim');
    });

    it('saves and loads a high resolution skin', () => {
        const doc = SkinDocument.createEmpty('hd', 'modern', 'slim', 'Layer', 2);
        const layer = doc.layers[0]!;
        if (layer.kind !== 'layer') throw new Error('expected a layer');
        view(layer.pixels)[30 * 128 + 31] = pack(5, 6, 7);
        const loaded = readNexSkin(writeNexSkin(doc));
        expect([loaded.scale, loaded.width, loaded.height, loaded.model]).toEqual([2, 128, 128, 'slim']);
        const first = loaded.layers[0]!;
        expect(first.kind === 'layer' && view(first.pixels)[30 * 128 + 31]).toBe(pack(5, 6, 7));
    });

    it('imports png skins of any supported size', () => {
        const rgba = new Uint8ClampedArray(128 * 128 * 4);
        const doc = documentFromImage('hd', rgba, 'modern', 'classic', 'hd-body', 'hd-outer', 2);
        expect([doc.width, doc.height, doc.scale]).toEqual([128, 128, 2]);
        expect(SkinDocument.fromImage('x', rgba, 128, 128, 'classic', 'l').scale).toBe(2);
        expect(() => SkinDocument.fromImage('x', rgba, 100, 100, 'classic', 'l')).toThrow();
    });

    it('detects slim arms in a high resolution skin', () => {
        const slim = new Uint8ClampedArray(128 * 128 * 4);
        expect(detectModel(slim, 128, 128)).toBe('slim');
        slim[(44 * 128 + 110) * 4 + 3] = 255;
        expect(detectModel(slim, 128, 128)).toBe('classic');
    });
});

describe('region compositing', () => {
    it('matches the full composite inside the region and leaves the rest alone', () => {
        for (const scale of [1, 2]) {
            const layout = getLayout('modern', 'classic', scale);
            const count = layout.width * layout.height;
            const doc = SkinDocument.createEmpty('t', 'modern', 'classic', 'a', scale);
            let seed = 12345 + scale;
            const random = () => {
                seed = (seed * 1664525 + 1013904223) >>> 0;
                return seed / 4294967296;
            };
            const fill = (target: 'base' | 'overlay' | 'atlas') => {
                const layer = createPixelLayer(target, target, layout.width, layout.height);
                for (let i = 0; i < count; i++) {
                    if (random() < 0.5) {
                        layer.pixels.set([random() * 255, random() * 255, random() * 255, random() * 255], i * 4);
                    }
                }
                return layer;
            };
            const base = fill('base');
            const overlay = fill('overlay');
            const clipped = fill('base');
            clipped.clip = true;
            clipped.blend = 'multiply';
            overlay.opacity = 0.7;
            doc.layers.push(base, clipped, overlay, fill('atlas'));
            const full = compositeDocument(doc, layout);
            const partial = new Uint8ClampedArray(count * 4).fill(7);
            const region = {x: 5 * scale, y: 3 * scale, w: 40 * scale, h: 50 * scale};
            compositeRegion(doc, layout, partial, region);
            for (let y = 0; y < layout.height; y++) {
                for (let x = 0; x < layout.width; x++) {
                    const inside = x >= region.x && x < region.x + region.w && y >= region.y && y < region.y + region.h;
                    for (let c = 0; c < 4; c++) {
                        const i = (y * layout.width + x) * 4 + c;
                        expect(partial[i]).toBe(inside ? full[i] : 7);
                    }
                }
            }
        }
    });
});
