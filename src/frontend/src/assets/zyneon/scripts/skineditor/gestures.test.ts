import {describe, expect, it} from "vitest";
import type {Object3D} from "three";
import {CLICK_REACTIONS, ENTRANCE_GESTURES, GESTURE_PAUSE, IDLE_GESTURES, type GestureRig} from "./gestures.ts";
import {PART_IDS, type PartId} from "./types.ts";

const rig = (): GestureRig => {
    const node = () => {
        const scale = {x: 1, y: 1, z: 1, setScalar: (value: number) => Object.assign(scale, {x: value, y: value, z: value})};
        return {rotation: {x: 0, y: 0, z: 0}, position: {x: 0, y: 0, z: 0}, scale} as unknown as Object3D;
    };
    const parts = Object.fromEntries(PART_IDS.map(part => [part, node()])) as Record<PartId, Object3D>;
    return {parts, model: node()};
};

const offsets = (value: GestureRig): number[] => {
    const nodes = [...Object.values(value.parts), value.model];
    const turn = (angle: number) => Math.abs(Math.atan2(Math.sin(angle), Math.cos(angle)));
    return nodes.flatMap(node => [turn(node.rotation.x), turn(node.rotation.y), turn(node.rotation.z), Math.abs(node.position.x), Math.abs(node.position.y), Math.abs(node.position.z), Math.abs(node.scale.x - 1)]);
};

describe('idle gestures', () => {
    it('has many gestures with unique ids and a valid pause between them', () => {
        expect(IDLE_GESTURES.length).toBeGreaterThanOrEqual(20);
        expect(new Set(IDLE_GESTURES.map(gesture => gesture.id)).size).toBe(IDLE_GESTURES.length);
        expect(GESTURE_PAUSE[0]).toBeGreaterThan(0);
        expect(GESTURE_PAUSE[1]).toBeGreaterThanOrEqual(GESTURE_PAUSE[0]);
    });

    it('starts and ends every gesture in the idle pose, so nothing jumps', () => {
        for (const gesture of [...IDLE_GESTURES, ...CLICK_REACTIONS]) {
            for (const progress of [0, 1]) {
                const value = rig();
                gesture.apply(progress, progress * gesture.duration, value);
                for (const offset of offsets(value)) {
                    expect(offset, gesture.id + ' at ' + progress).toBeLessThan(1e-6);
                }
            }
        }
    });

    it('ends every entrance in the idle pose and starts it away from there', () => {
        expect(ENTRANCE_GESTURES.length).toBeGreaterThanOrEqual(5);
        for (const gesture of ENTRANCE_GESTURES) {
            const end = rig();
            gesture.apply(1, gesture.duration, end);
            for (const offset of offsets(end)) {
                expect(offset, gesture.id + ' at the end').toBeLessThan(1e-6);
            }
            const start = rig();
            gesture.apply(0, 0, start);
            expect(Math.max(...offsets(start)), gesture.id + ' at the start').toBeGreaterThan(0.5);
        }
    });

    it('moves something in the middle of every gesture', () => {
        for (const gesture of [...IDLE_GESTURES, ...CLICK_REACTIONS, ...ENTRANCE_GESTURES]) {
            let largest = 0;
            for (let step = 1; step < 20; step++) {
                const value = rig();
                const progress = step / 20;
                gesture.apply(progress, progress * gesture.duration, value);
                largest = Math.max(largest, ...offsets(value));
            }
            expect(largest, gesture.id).toBeGreaterThan(0.1);
        }
    });
});
