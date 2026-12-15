import {describe, expect, it} from "vitest";
import type {Object3D} from "three";
import {CLICK_REACTIONS, easterSunday, GRAB_REACTIONS, SPIN_FALLS, type EffectContext, ENTRANCE_GESTURES, GESTURE_PAUSE, HOLIDAY_GESTURES, holidayOf, IDLE_GESTURES, type GestureRig, SEASONAL_GESTURES, seasonOf} from "./gestures.ts";
import type {ParticleOptions} from "./particles.ts";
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
        for (const gesture of [...IDLE_GESTURES, ...CLICK_REACTIONS, ...SEASONAL_GESTURES, ...HOLIDAY_GESTURES, GRAB_REACTIONS.escaped, GRAB_REACTIONS.kept, GRAB_REACTIONS.thrown, ...SPIN_FALLS]) {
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
        for (const gesture of [...IDLE_GESTURES, ...CLICK_REACTIONS, ...ENTRANCE_GESTURES, ...SEASONAL_GESTURES, ...HOLIDAY_GESTURES, GRAB_REACTIONS.escaped, GRAB_REACTIONS.kept, GRAB_REACTIONS.thrown, ...SPIN_FALLS]) {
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

    it('has gestures for every season and maps the months to seasons', () => {
        for (const season of ['winter', 'spring', 'summer', 'autumn']) {
            expect(SEASONAL_GESTURES.filter(gesture => gesture.season === season).length, season).toBeGreaterThanOrEqual(2);
        }
        expect(seasonOf(new Date(2026, 11, 14))).toBe('winter');
        expect(seasonOf(new Date(2027, 0, 5))).toBe('winter');
        expect(seasonOf(new Date(2027, 3, 1))).toBe('spring');
        expect(seasonOf(new Date(2027, 6, 1))).toBe('summer');
        expect(seasonOf(new Date(2027, 9, 31))).toBe('autumn');
    });

    it('runs every effect and only makes finite particles', () => {
        const spawned: ParticleOptions[] = [];
        const fx: EffectContext = {spawn: options => spawned.push(options), point: (_part, x, y, z) => [x, y, z]};
        for (const gesture of [...IDLE_GESTURES, ...CLICK_REACTIONS, ...ENTRANCE_GESTURES, ...SEASONAL_GESTURES, ...HOLIDAY_GESTURES, GRAB_REACTIONS.escaped, GRAB_REACTIONS.kept, GRAB_REACTIONS.thrown, ...SPIN_FALLS]) {
            for (const effect of gesture.effects ?? []) {
                expect(effect.at, gesture.id).toBeGreaterThanOrEqual(0);
                expect(effect.at, gesture.id).toBeLessThan(1);
                effect.run(fx, effect.at * gesture.duration);
            }
        }
        expect(spawned.length).toBeGreaterThan(100);
        for (const particle of spawned) {
            expect(particle.life).toBeGreaterThan(0);
            const positions = [particle.position, ...(particle.path ? [particle.path(0), particle.path(particle.life / 2)] : [])];
            for (const position of positions) {
                expect(position.every(Number.isFinite)).toBe(true);
            }
        }
    });

    it('finds the holidays and their gestures', () => {
        expect(easterSunday(2026).toDateString()).toBe(new Date(2026, 3, 5).toDateString());
        expect(easterSunday(2027).toDateString()).toBe(new Date(2027, 2, 28).toDateString());
        expect(holidayOf(new Date(2026, 11, 6))).toBe('nicholas');
        expect(holidayOf(new Date(2026, 11, 24))).toBe('christmas');
        expect(holidayOf(new Date(2026, 11, 31))).toBe('newYear');
        expect(holidayOf(new Date(2027, 0, 1))).toBe('newYear');
        expect(holidayOf(new Date(2027, 1, 14))).toBe('valentine');
        expect(holidayOf(new Date(2027, 2, 26))).toBe('easter');
        expect(holidayOf(new Date(2027, 2, 29))).toBe('easter');
        expect(holidayOf(new Date(2027, 2, 30))).toBeNull();
        expect(holidayOf(new Date(2026, 9, 31))).toBe('halloween');
        expect(holidayOf(new Date(2026, 11, 14))).toBeNull();
        for (const holiday of ['nicholas', 'christmas', 'newYear', 'valentine', 'easter', 'halloween']) {
            expect(HOLIDAY_GESTURES.filter(gesture => gesture.holiday === holiday).length, holiday).toBeGreaterThanOrEqual(2);
        }
    });
});
