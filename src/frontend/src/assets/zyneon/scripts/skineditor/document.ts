import type {BlendMode, LayerTarget, SkinFormat, SkinModel} from "./types.ts";
import {detectSkinSize, getLayout, skinHeight, skinWidth, type SkinLayout} from "./layout.ts";

/** What layers and groups have in common. */
export interface LayerNodeBase {
    id: string;
    name: string;
    visible: boolean;
    locked: boolean;
    opacity: number;
}

/**
 * A layer with pixels. Its `pixels` are stored in the coordinates of its `target`, see {@link LayerTarget}. With
 * `clip` the layer only shows where the next unclipped layer below has pixels (a clipping mask).
 */
export interface PixelLayer extends LayerNodeBase {
    kind: 'layer';
    target: LayerTarget;
    blend: BlendMode;
    clip: boolean;
    pixels: Uint8ClampedArray;
}

/** A group of layers, shown and blended together. */
export interface LayerGroup extends LayerNodeBase {
    kind: 'group';
    collapsed: boolean;
    children: LayerNode[];
}

/** A layer or a group in the layer tree. */
export type LayerNode = PixelLayer | LayerGroup;

/** Where a node lies in the layer tree. */
export interface NodeLocation {
    node: LayerNode;
    siblings: LayerNode[];
    index: number;
    parent: LayerGroup | null;
}

/** A copy of the document state, used for undo of changes to the layer tree. */
export interface DocumentSnapshot {
    name: string;
    format: SkinFormat;
    model: SkinModel;
    scale: number;
    layers: LayerNode[];
}

let idCounter = 0;

/**
 * @returns a new random id for layers and groups
 */
export function createId(): string {
    idCounter++;
    if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
        return crypto.randomUUID().replace(/-/g, '').substring(0, 12);
    }
    return Date.now().toString(36) + idCounter.toString(36) + Math.random().toString(36).substring(2, 6);
}

/**
 * Creates a visible, unlocked layer with normal blending.
 *
 * @param pixels the initial pixels, transparent if omitted
 */
export function createPixelLayer(name: string, target: LayerTarget, width: number, height: number, pixels?: Uint8ClampedArray): PixelLayer {
    return {
        id: createId(),
        kind: 'layer',
        name,
        visible: true,
        locked: false,
        opacity: 1,
        target,
        blend: 'normal',
        clip: false,
        pixels: pixels ?? new Uint8ClampedArray(width * height * 4)
    };
}

/** Creates a visible, expanded group. */
export function createGroup(name: string, children: LayerNode[] = []): LayerGroup {
    return {
        id: createId(),
        kind: 'group',
        name,
        visible: true,
        locked: false,
        opacity: 1,
        collapsed: false,
        children
    };
}

/**
 * Copies a node with its children and pixels.
 *
 * @param keepIds `false` to give the copy and its children new ids
 */
export function cloneNode(node: LayerNode, keepIds: boolean = true): LayerNode {
    if (node.kind === 'layer') {
        return {...node, id: keepIds ? node.id : createId(), pixels: new Uint8ClampedArray(node.pixels)};
    }
    return {...node, id: keepIds ? node.id : createId(), children: node.children.map(child => cloneNode(child, keepIds))};
}

/**
 * A skin made of layers: its name, texture format, arm model, resolution and layer tree. The first node of `layers`
 * lies on top. The resolution is the `scale`: texels per model pixel, 1 for the standard 64 pixel wide texture, 2 for
 * 128 pixels and so on. Saved as `.nexskin` file, see `nexskin.ts`.
 */
export class SkinDocument {

    name: string;
    format: SkinFormat;
    model: SkinModel;
    scale: number;
    layers: LayerNode[];

    constructor(name: string, format: SkinFormat, model: SkinModel, layers: LayerNode[] = [], scale: number = 1) {
        this.name = name;
        this.format = format;
        this.model = model;
        this.layers = layers;
        this.scale = scale;
    }

    get width(): number {
        return skinWidth(this.scale);
    }

    get height(): number {
        return skinHeight(this.format, this.scale);
    }

    /** @returns the layout of the format, model and scale of the document */
    get layout(): SkinLayout {
        return getLayout(this.format, this.model, this.scale);
    }

    static createEmpty(name: string, format: SkinFormat = 'modern', model: SkinModel = 'classic', layerName: string = 'Layer 1', scale: number = 1): SkinDocument {
        const doc = new SkinDocument(name, format, model, [], scale);
        doc.layers.push(createPixelLayer(layerName, 'base', skinWidth(scale), skinHeight(format, scale)));
        return doc;
    }

    static fromImage(name: string, rgba: Uint8ClampedArray, width: number, height: number, model: SkinModel, layerName: string): SkinDocument {
        const size = detectSkinSize(width, height);
        if (!size) {
            throw new Error(`Unsupported skin size ${width}x${height}, expected a multiple of 64 wide and as high or half as high`);
        }
        const doc = new SkinDocument(name, size.format, model, [], size.scale);
        doc.layers.push(createPixelLayer(layerName, 'atlas', width, height, new Uint8ClampedArray(rgba)));
        return doc;
    }

    find(id: string | null | undefined): NodeLocation | null {
        if (!id) return null;
        const search = (siblings: LayerNode[], parent: LayerGroup | null): NodeLocation | null => {
            for (let i = 0; i < siblings.length; i++) {
                const node = siblings[i]!;
                if (node.id === id) return {node, siblings, index: i, parent};
                if (node.kind === 'group') {
                    const found = search(node.children, node);
                    if (found) return found;
                }
            }
            return null;
        };
        return search(this.layers, null);
    }

    findLayer(id: string | null | undefined): PixelLayer | null {
        const location = this.find(id);
        return location && location.node.kind === 'layer' ? location.node : null;
    }

    allLayers(): PixelLayer[] {
        const out: PixelLayer[] = [];
        const walk = (nodes: LayerNode[]) => {
            for (const node of nodes) {
                if (node.kind === 'layer') out.push(node);
                else walk(node.children);
            }
        };
        walk(this.layers);
        return out;
    }

    isEffectivelyLocked(id: string): boolean {
        let location = this.find(id);
        while (location) {
            if (location.node.locked) return true;
            location = location.parent ? this.find(location.parent.id) : null;
        }
        return false;
    }

    isEffectivelyVisible(id: string): boolean {
        let location = this.find(id);
        while (location) {
            if (!location.node.visible) return false;
            location = location.parent ? this.find(location.parent.id) : null;
        }
        return true;
    }

    contains(ancestorId: string, id: string): boolean {
        if (ancestorId === id) return true;
        const ancestor = this.find(ancestorId);
        if (!ancestor || ancestor.node.kind !== 'group') return false;
        const walk = (nodes: LayerNode[]): boolean => nodes.some(node => node.id === id || (node.kind === 'group' && walk(node.children)));
        return walk(ancestor.node.children);
    }

    snapshot(): DocumentSnapshot {
        return {
            name: this.name,
            format: this.format,
            model: this.model,
            scale: this.scale,
            layers: this.layers.map(node => cloneNode(node))
        };
    }

    restore(snapshot: DocumentSnapshot) {
        this.name = snapshot.name;
        this.format = snapshot.format;
        this.model = snapshot.model;
        this.scale = snapshot.scale;
        this.layers = snapshot.layers.map(node => cloneNode(node));
    }
}
