import {describe, expect, it} from "vitest";
import {Mesh, MeshBasicMaterial, Vector3} from "three";
import {buildProp, type PropModel} from "./props.ts";
import bedSource from "../../../../../public/assets/zyneon/img/models/skin_anim_bed.bbmodel?raw";
import doorSource from "../../../../../public/assets/zyneon/img/models/skin_anim_door.bbmodel?raw";

/**
 * @returns a shipped prop model from the source of its file
 */
function shipped(source: string): PropModel {
    return {model: JSON.parse(source), texture: ''};
}

describe('props', () => {
    it('builds the shipped bed and door with the groups the animations move', () => {
        const bed = buildProp(shipped(bedSource), new MeshBasicMaterial());
        const door = buildProp(shipped(doorSource), new MeshBasicMaterial());
        expect(bed.groups.get('blanket')).toBeDefined();
        expect(door.groups.get('leaf')).toBeDefined();
        for (const prop of [bed, door]) {
            let meshes = 0;
            prop.root.traverse(object => {
                if (object instanceof Mesh) meshes++;
            });
            expect(meshes).toBeGreaterThan(5);
        }
    });

    it('reads groups of Blockbench 4 and Blockbench 5 files alike', () => {
        const cube = {uuid: 'c', from: [0, 0, 0], to: [2, 2, 2], faces: {north: {uv: [0, 0, 2, 2], texture: 0}}};
        const old = buildProp({texture: '', model: {elements: [cube], outliner: [{name: 'leaf', origin: [1, 2, 3], children: ['c']}]}} as unknown as PropModel, new MeshBasicMaterial());
        const current = buildProp({texture: '', model: {elements: [cube], groups: [{uuid: 'g', name: 'leaf', origin: [1, 2, 3]}], outliner: [{uuid: 'g', children: ['c']}]}} as unknown as PropModel, new MeshBasicMaterial());
        for (const prop of [old, current]) {
            const leaf = prop.groups.get('leaf');
            expect(leaf?.position.toArray()).toEqual([1, 2, 3]);
            prop.root.updateMatrixWorld(true);
            const center = new Vector3();
            leaf!.children[0]!.children[0]!.getWorldPosition(center);
            expect(center.toArray()).toEqual([1, 1, 1]);
        }
    });
});
