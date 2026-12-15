import {BoxGeometry, BufferAttribute, Euler, Group, Mesh, MeshBasicMaterial, NearestFilter, SRGBColorSpace, type Texture, TextureLoader, Vector3} from "three";
import type {Vec3} from "./types.ts";

/** The Blockbench model of the bed of the sleep animation, it needs a group named `blanket`. */
export const BED_MODEL = '/assets/zyneon/img/models/skin_anim_bed.bbmodel';
/** The Blockbench model of the door the player storms off through, it needs a group named `leaf`. */
export const DOOR_MODEL = '/assets/zyneon/img/models/skin_anim_door.bbmodel';
/** The inside length of the bed in model pixels, as long as the lying player. */
export const BED_INSIDE = 32;
/** The width of the door opening, in model pixels. */
export const DOOR_WIDTH = 17;
/** The shading of the faces of a cube, in the order of three.js: east, west, up, down, south, north. */
const SHADES = [0.78, 0.78, 1, 0.5, 0.9, 0.66];
/** The faces of a cube in Blockbench, in the order of the faces of a three.js box. */
const FACES = ['east', 'west', 'up', 'down', 'south', 'north'] as const;
/** The corners of a face of a three.js box in turning order: top left, top right, bottom right, bottom left. */
const CORNER_TURN = [0, 1, 3, 2];

/** A face of a cube in a Blockbench model. */
interface BlockbenchFace {
    /** The area in the texture: left, top, right, bottom in texels, swapped to mirror. */
    uv?: [number, number, number, number];
    /** The texture, `null` hides the face. */
    texture?: number | string | null;
    /** How far the texture is turned clockwise, in degrees: 0, 90, 180 or 270. */
    rotation?: number;
}

/** A cube in a Blockbench model, in model pixels. */
interface BlockbenchElement {
    /** The name, for people only. */
    name?: string;
    /** `cube`, other kinds are left out. */
    type?: string;
    /** The id that groups refer to. */
    uuid: string;
    /** The corner with the smallest coordinates. */
    from: Vec3;
    /** The corner with the largest coordinates. */
    to: Vec3;
    /** The point the cube turns around. */
    origin?: Vec3;
    /** The turn in degrees around x, y and z. */
    rotation?: Vec3;
    /** How much bigger the cube is drawn on every side, without changing its texture. */
    inflate?: number;
    /** `false` leaves the cube out. */
    visibility?: boolean;
    /** The faces, a missing face is not drawn. */
    faces: Partial<Record<typeof FACES[number], BlockbenchFace>>;
}

/**
 * A group in the outline of a Blockbench model. Up to Blockbench 4 the outline holds the whole group, from Blockbench 5
 * on only its id and children, the rest is in {@link BlockbenchModel.groups}.
 */
interface BlockbenchGroup {
    /** The id, links the outline to the group data of Blockbench 5. */
    uuid?: string;
    /** The name, the code looks up groups by name. */
    name?: string;
    /** The point the group turns around, in model pixels. */
    origin?: Vec3;
    /** The turn in degrees around x, y and z. */
    rotation?: Vec3;
    /** `false` leaves the group out. */
    visibility?: boolean;
    /** The ids of cubes and the groups inside. */
    children: (string | BlockbenchGroup)[];
}

/** A texture of a Blockbench model. */
interface BlockbenchTexture {
    /** The file next to the model, relative to it. */
    relative_path?: string;
    /** The image itself as a data URL, used when there is no relative path. */
    source?: string;
}

/** The parts of a Blockbench project file (`.bbmodel`) that props use. */
interface BlockbenchModel {
    /** The size of the texture in texels that the face areas refer to. */
    resolution?: { width: number, height: number };
    /** The cubes. */
    elements: BlockbenchElement[];
    /** The groups and the cubes outside groups. */
    outliner: (string | BlockbenchGroup)[];
    /** The data of the groups from Blockbench 5 on, by id; the outline only holds their ids and children. */
    groups?: BlockbenchGroup[];
    /** The textures, only the first one is used. */
    textures?: BlockbenchTexture[];
}

/** A model loaded for props, ready to build. */
export interface PropModel {
    /** The model as Blockbench saved it. */
    model: BlockbenchModel;
    /** Where its texture is. */
    texture: string;
}

/** A built prop: everything in one group, and its named groups to move them. */
export interface Prop {
    /** The whole prop. */
    root: Group;
    /** The groups by their names in Blockbench. */
    groups: Map<string, Group>;
}

/**
 * Loads a Blockbench project file of a prop. Its texture is the first one of the model, a file next to it
 * (`relative_path`) or else embedded.
 *
 * @param url where the `.bbmodel` file is
 */
export async function loadPropModel(url: string): Promise<PropModel> {
    const response = await fetch(url);
    if (!response.ok) throw new Error('Could not load the prop model ' + url + ': ' + response.status);
    const model = await response.json() as BlockbenchModel;
    if (!Array.isArray(model.elements) || !Array.isArray(model.outliner)) throw new Error('Not a Blockbench model: ' + url);
    const texture = model.textures?.[0];
    let textureUrl: string | null = null;
    if (texture?.relative_path) {
        textureUrl = new URL(texture.relative_path.replace(/\\/g, '/'), new URL(url, window.location.href)).href;
    } else if (texture?.source) {
        textureUrl = texture.source;
    }
    if (!textureUrl) throw new Error('The prop model has no texture: ' + url);
    return {model, texture: textureUrl};
}

/**
 * Creates the material of a prop, its texture loads in the background. Transparent texels are left out.
 *
 * @param url the texture
 * @param onLoad called when the texture is there, to draw the view again
 */
export function propMaterial(url: string, onLoad: () => void): MeshBasicMaterial {
    const texture: Texture = new TextureLoader().load(url, onLoad);
    texture.magFilter = NearestFilter;
    texture.minFilter = NearestFilter;
    texture.generateMipmaps = false;
    texture.colorSpace = SRGBColorSpace;
    return new MeshBasicMaterial({map: texture, vertexColors: true, alphaTest: 0.5});
}

/**
 * Builds a prop from its Blockbench model: groups become three.js groups that turn around their origin, cubes become
 * boxes with their faces from the texture, shaded per side like the player.
 */
export function buildProp(prop: PropModel, material: MeshBasicMaterial): Prop {
    const model = prop.model;
    const size: [number, number] = [model.resolution?.width ?? 16, model.resolution?.height ?? 16];
    const elements = new Map(model.elements.map(element => [element.uuid, element]));
    const groupData = new Map((model.groups ?? []).filter(group => group.uuid).map(group => [group.uuid!, group]));
    const groups = new Map<string, Group>();
    const root = new Group();
    const add = (parent: Group, parentOrigin: Vector3, children: (string | BlockbenchGroup)[]) => {
        for (const child of children) {
            if (typeof child === 'string') {
                const element = elements.get(child);
                if (element) addElement(parent, parentOrigin, element, size, material);
                continue;
            }
            const data = child.uuid ? groupData.get(child.uuid) : undefined;
            const info: BlockbenchGroup = {...data, ...child, name: child.name ?? data?.name, origin: child.origin ?? data?.origin, rotation: child.rotation ?? data?.rotation, visibility: child.visibility ?? data?.visibility};
            if (info.visibility === false) continue;
            const origin = vector(info.origin);
            const group = new Group();
            group.name = info.name ?? '';
            group.position.copy(origin).sub(parentOrigin);
            group.rotation.copy(euler(info.rotation));
            parent.add(group);
            if (info.name && !groups.has(info.name)) groups.set(info.name, group);
            add(group, origin, child.children ?? []);
        }
    };
    add(root, new Vector3(), model.outliner);
    return {root, groups};
}

/**
 * @returns a point of a Blockbench model, the origin if missing
 */
function vector(value: Vec3 | undefined): Vector3 {
    return new Vector3(value?.[0] ?? 0, value?.[1] ?? 0, value?.[2] ?? 0);
}

/**
 * @returns a turn of a Blockbench model in degrees as a three.js turn, in the order Blockbench applies it
 */
function euler(rotation: Vec3 | undefined): Euler {
    const radians = Math.PI / 180;
    return new Euler((rotation?.[0] ?? 0) * radians, (rotation?.[1] ?? 0) * radians, (rotation?.[2] ?? 0) * radians, 'ZYX');
}

/**
 * Adds a cube of a Blockbench model to its group.
 *
 * @param parentOrigin the origin of the group in model pixels, the cube is placed relative to it
 * @param textureSize the size of the texture in texels that the face areas refer to
 */
function addElement(parent: Group, parentOrigin: Vector3, element: BlockbenchElement, textureSize: [number, number], material: MeshBasicMaterial) {
    if (element.visibility === false || (element.type !== undefined && element.type !== 'cube')) return;
    const inflate = element.inflate ?? 0;
    const from = vector(element.from).subScalar(inflate);
    const to = vector(element.to).addScalar(inflate);
    const dimensions = new Vector3().subVectors(to, from);
    const geometry = new BoxGeometry(Math.max(dimensions.x, 0.001), Math.max(dimensions.y, 0.001), Math.max(dimensions.z, 0.001));
    const uvs = geometry.getAttribute('uv') as BufferAttribute;
    const defaults = Array.from({length: 24}, (_, index) => [uvs.getX(index), uvs.getY(index)] as const);
    const colors = new Float32Array(24 * 3);
    const shown: number[] = [];
    FACES.forEach((name, face) => {
        const data = element.faces[name];
        if (!data?.uv || data.texture === null) return;
        shown.push(face);
        const [left, top, right, bottom] = data.uv;
        const turns = Math.round((data.rotation ?? 0) / 90) & 3;
        for (let corner = 0; corner < 4; corner++) {
            const index = face * 4 + corner;
            const position = CORNER_TURN.indexOf(corner);
            const source = face * 4 + CORNER_TURN[(position - turns + 4) % 4]!;
            const [across, up] = defaults[source]!;
            uvs.setXY(index, (left + across * (right - left)) / textureSize[0], 1 - (top + (1 - up) * (bottom - top)) / textureSize[1]);
            colors.fill(SHADES[face]!, index * 3, index * 3 + 3);
        }
    });
    uvs.needsUpdate = true;
    geometry.setAttribute('color', new BufferAttribute(colors, 3));
    const index = geometry.getIndex();
    if (index && shown.length < 6) {
        const kept: number[] = [];
        for (const face of shown) {
            for (let i = face * 6; i < face * 6 + 6; i++) kept.push(index.getX(i));
        }
        geometry.setIndex(kept);
        geometry.clearGroups();
    }
    const mesh = new Mesh(geometry, material);
    const center = new Vector3().addVectors(from, to).multiplyScalar(0.5);
    const origin = element.origin ? vector(element.origin) : center;
    const pivot = new Group();
    pivot.position.copy(origin).sub(parentOrigin);
    pivot.rotation.copy(euler(element.rotation));
    mesh.position.copy(center).sub(origin);
    pivot.add(mesh);
    parent.add(pivot);
}
