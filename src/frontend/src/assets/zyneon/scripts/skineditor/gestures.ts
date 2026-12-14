import type {Object3D} from "three";
import type {PartId} from "./types.ts";

/** What a gesture can move: the parts of the player (rotated around their joints) and the whole model. */
export interface GestureRig {
    parts: Record<PartId, Object3D>;
    model: Object3D;
}

/** A short movement the player makes now and then while standing idle in the skin library. */
export interface IdleGesture {
    /** A name for logs and tests. */
    id: string;
    /** How long the gesture takes, in seconds. */
    duration: number;
    /**
     * Adds the movement on top of the idle pose.
     *
     * @param progress how far the gesture is, from 0 to 1
     * @param seconds the seconds since the gesture started
     */
    apply(progress: number, seconds: number, rig: GestureRig): void;
}

/**
 * @returns a smooth step from 0 to 1
 */
function smooth(value: number): number {
    const clamped = Math.min(1, Math.max(0, value));
    return clamped * clamped * (3 - 2 * clamped);
}

/**
 * @returns how strong a gesture is: rises during the first `edge` of its time, holds, and falls during the last `edge`
 */
function envelope(progress: number, edge: number = 0.2): number {
    return smooth(progress / edge) * smooth((1 - progress) / edge);
}

/**
 * @returns a bounce from 0 up to 1 and down again over the progress from 0 to 1
 */
function arc(progress: number): number {
    return Math.sin(Math.min(1, Math.max(0, progress)) * Math.PI);
}

/** The idle gestures, one of them is picked by chance. Right is the player's right side (negative x). */
export const IDLE_GESTURES: IdleGesture[] = [
    {
        id: 'waveRight', duration: 2, apply: (p, s, {parts}) => {
            const e = envelope(p);
            parts.rightArm.rotation.z += -2.8 * e + Math.sin(s * 14) * 0.3 * e;
            parts.head.rotation.y -= 0.2 * e;
        }
    },
    {
        id: 'waveLeft', duration: 2, apply: (p, s, {parts}) => {
            const e = envelope(p);
            parts.leftArm.rotation.z += 2.8 * e + Math.sin(s * 14) * 0.3 * e;
            parts.head.rotation.y += 0.2 * e;
        }
    },
    {
        id: 'lookAround', duration: 3.2, apply: (p, _s, {parts}) => {
            const left = smooth(p / 0.25) * (1 - smooth((p - 0.4) / 0.2));
            const right = smooth((p - 0.45) / 0.2) * (1 - smooth((p - 0.8) / 0.2));
            parts.head.rotation.y += 0.7 * left - 0.7 * right;
        }
    },
    {
        id: 'lookUp', duration: 2.2, apply: (p, _s, {parts}) => {
            parts.head.rotation.x -= 0.55 * envelope(p, 0.25);
        }
    },
    {
        id: 'lookDown', duration: 2, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.25);
            parts.head.rotation.x += 0.6 * e;
            parts.head.rotation.y += 0.15 * e;
        }
    },
    {
        id: 'nod', duration: 1.4, apply: (p, s, {parts}) => {
            parts.head.rotation.x += Math.abs(Math.sin(s * 9)) * 0.3 * envelope(p, 0.15);
        }
    },
    {
        id: 'shakeHead', duration: 1.4, apply: (p, s, {parts}) => {
            parts.head.rotation.y += Math.sin(s * 12) * 0.35 * envelope(p, 0.15);
        }
    },
    {
        id: 'tiltHead', duration: 2, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.25);
            parts.head.rotation.z += 0.35 * e;
            parts.head.rotation.y -= 0.15 * e;
        }
    },
    {
        id: 'stretch', duration: 2.6, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.3);
            parts.rightArm.rotation.z -= 2.9 * e;
            parts.leftArm.rotation.z += 2.9 * e;
            parts.head.rotation.x -= 0.3 * e;
        }
    },
    {
        id: 'shrug', duration: 1.6, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.25);
            parts.rightArm.rotation.x -= 0.5 * e;
            parts.rightArm.rotation.z -= 0.45 * e;
            parts.leftArm.rotation.x -= 0.5 * e;
            parts.leftArm.rotation.z += 0.45 * e;
            parts.head.rotation.z += 0.18 * e;
        }
    },
    {
        id: 'jump', duration: 0.8, apply: (p, _s, {parts, model}) => {
            const height = arc(p);
            model.position.y += 4 * height;
            parts.rightArm.rotation.z -= 0.4 * height;
            parts.leftArm.rotation.z += 0.4 * height;
            parts.rightLeg.rotation.x -= 0.2 * height;
            parts.leftLeg.rotation.x += 0.2 * height;
        }
    },
    {
        id: 'doubleHop', duration: 1.3, apply: (p, _s, {model}) => {
            const hop = p < 0.5 ? arc(p / 0.5) : arc((p - 0.5) / 0.5);
            model.position.y += 2.2 * hop;
        }
    },
    {
        id: 'spin', duration: 1.6, apply: (p, _s, {model}) => {
            model.rotation.y += Math.PI * 2 * smooth(p);
            model.position.y += 1.5 * arc(p);
        }
    },
    {
        id: 'lookBehind', duration: 2.6, apply: (p, _s, {parts, model}) => {
            const e = envelope(p, 0.3);
            model.rotation.y += 0.7 * e;
            parts.head.rotation.y += 0.5 * e;
        }
    },
    {
        id: 'tapFoot', duration: 2, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.15);
            parts.rightLeg.rotation.x -= (0.15 + Math.abs(Math.sin(s * 9)) * 0.15) * e;
            parts.rightLeg.rotation.z -= 0.12 * e;
        }
    },
    {
        id: 'kick', duration: 1, apply: (p, _s, {parts}) => {
            const kick = arc(p);
            parts.rightLeg.rotation.x -= 1.1 * kick;
            parts.rightArm.rotation.x += 0.5 * kick;
            parts.leftArm.rotation.x -= 0.5 * kick;
        }
    },
    {
        id: 'armCircle', duration: 1.8, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.15);
            parts.rightArm.rotation.x -= Math.PI * 2 * smooth(p) * e;
            parts.rightArm.rotation.z -= 0.25 * e;
        }
    },
    {
        id: 'scratchHead', duration: 2.2, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.25);
            parts.rightArm.rotation.x -= (2.5 + Math.sin(s * 16) * 0.12 * e) * e;
            parts.rightArm.rotation.z += 0.35 * e;
            parts.head.rotation.z -= 0.2 * e;
        }
    },
    {
        id: 'lookAtHand', duration: 2.4, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.25);
            parts.rightArm.rotation.x -= 1.2 * e;
            parts.rightArm.rotation.y += Math.sin(s * 3) * 0.3 * e;
            parts.head.rotation.x += 0.35 * e;
            parts.head.rotation.y -= 0.3 * e;
        }
    },
    {
        id: 'point', duration: 1.8, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.2);
            parts.rightArm.rotation.x -= 1.55 * e;
            parts.rightArm.rotation.z -= 0.2 * e;
            parts.head.rotation.y -= 0.25 * e;
        }
    },
    {
        id: 'salute', duration: 1.8, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.2);
            parts.rightArm.rotation.x -= 2.3 * e;
            parts.rightArm.rotation.z += 0.65 * e;
        }
    },
    {
        id: 'clap', duration: 2, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.2);
            const clap = (Math.sin(s * 14) * 0.5 + 0.5) * 0.35 * e;
            parts.rightArm.rotation.x -= 1.25 * e;
            parts.leftArm.rotation.x -= 1.25 * e;
            parts.rightArm.rotation.y -= 0.3 * e - clap;
            parts.leftArm.rotation.y += 0.3 * e - clap;
        }
    },
    {
        id: 'bow', duration: 2, apply: (p, _s, {parts, model}) => {
            const e = envelope(p, 0.3);
            model.rotation.x += 0.3 * e;
            parts.head.rotation.x += 0.3 * e;
            parts.rightArm.rotation.x -= 0.25 * e;
        }
    },
    {
        id: 'sway', duration: 2.4, apply: (p, s, {model}) => {
            model.rotation.z += Math.sin(s * 5) * 0.12 * envelope(p, 0.2);
        }
    },
    {
        id: 'balance', duration: 2.4, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.2);
            parts.rightArm.rotation.z -= 1.45 * e;
            parts.leftArm.rotation.z += 1.45 * e;
            parts.leftLeg.rotation.z += 0.35 * e;
            model.rotation.z += Math.sin(s * 4) * 0.08 * e;
        }
    },
    {
        id: 'dance', duration: 3, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.12);
            const beat = Math.sin(s * 8);
            parts.rightArm.rotation.z -= (1.2 + beat * 0.8) * e;
            parts.leftArm.rotation.z += (1.2 - beat * 0.8) * e;
            parts.head.rotation.z += beat * 0.15 * e;
            parts.rightLeg.rotation.z -= Math.max(0, beat) * 0.25 * e;
            parts.leftLeg.rotation.z -= Math.min(0, beat) * 0.25 * e;
            model.position.y += Math.abs(Math.cos(s * 8)) * 0.8 * e;
        }
    },
    {
        id: 'flex', duration: 1.8, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.2);
            parts.rightArm.rotation.z -= 1.5 * e;
            parts.leftArm.rotation.z += 1.5 * e;
            parts.rightArm.rotation.x -= 0.5 * e;
            parts.leftArm.rotation.x -= 0.5 * e;
            parts.head.rotation.x -= 0.15 * e;
        }
    },
    {
        id: 'yawn', duration: 2.6, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.3);
            parts.head.rotation.x -= 0.45 * e;
            parts.rightArm.rotation.x -= 2.4 * e;
            parts.rightArm.rotation.z += 0.3 * e;
        }
    }
];

/** How the player reacts when it is clicked, one of them is picked by chance. */
export const CLICK_REACTIONS: IdleGesture[] = [
    {
        id: 'flinch', duration: 0.9, apply: (p, _s, {parts, model}) => {
            const e = smooth(p / 0.12) * (1 - smooth((p - 0.35) / 0.65));
            model.rotation.x -= 0.18 * e;
            model.position.z -= 1.2 * e;
            parts.head.rotation.x -= 0.25 * e;
            parts.rightArm.rotation.x -= 1.5 * e;
            parts.leftArm.rotation.x -= 1.5 * e;
            parts.rightArm.rotation.z += 0.45 * e;
            parts.leftArm.rotation.z -= 0.45 * e;
        }
    },
    {
        id: 'startle', duration: 0.8, apply: (p, _s, {parts, model}) => {
            const hop = arc(p / 0.55);
            const e = smooth(p / 0.1) * (1 - smooth((p - 0.45) / 0.55));
            model.position.y += 2.5 * hop;
            model.position.z -= 1.5 * e;
            parts.rightArm.rotation.z -= 1.9 * e;
            parts.leftArm.rotation.z += 1.9 * e;
            parts.head.rotation.x -= 0.2 * e;
        }
    },
    {
        id: 'recoil', duration: 1, apply: (p, s, {parts, model}) => {
            const e = smooth(p / 0.1) * (1 - smooth((p - 0.3) / 0.7));
            model.rotation.x -= 0.12 * e;
            parts.head.rotation.x -= 0.4 * e;
            parts.head.rotation.y += Math.sin(s * 18) * 0.15 * e;
            parts.rightArm.rotation.x -= 2.4 * e;
            parts.rightArm.rotation.z += 0.5 * e;
        }
    }
];

/** The direction to the left edge of the skin library view, seen from its default camera. */
const SCREEN_LEFT: [number, number] = [-0.825, -0.565];
/** How far outside the view the player starts when it walks in, in model pixels. */
const OUTSIDE = 32;
/** The turn of a player that walks from the left to the middle. */
const FACE_RIGHT = Math.atan2(-SCREEN_LEFT[0], -SCREEN_LEFT[1]);
/** The turn of a player that walks from the right to the middle. */
const FACE_LEFT = Math.atan2(SCREEN_LEFT[0], SCREEN_LEFT[1]);

/**
 * Moves the whole model along the left-right axis of the view.
 *
 * @param offset negative to the left, positive to the right, in model pixels
 */
function slide(model: Object3D, offset: number): void {
    model.position.x -= SCREEN_LEFT[0] * offset;
    model.position.z -= SCREEN_LEFT[1] * offset;
}

/**
 * Swings arms and legs like walking.
 *
 * @param strength 0 for standing still, 1 for a full step
 */
function walkCycle(parts: Record<PartId, Object3D>, seconds: number, strength: number): void {
    const swing = Math.sin(seconds * 9) * 0.65 * strength;
    parts.rightLeg.rotation.x += swing;
    parts.leftLeg.rotation.x -= swing;
    parts.rightArm.rotation.x -= swing * 0.8;
    parts.leftArm.rotation.x += swing * 0.8;
}

/**
 * @returns the height of a fall from `height` that lands at `land` (progress), accelerating like gravity
 */
function fall(progress: number, land: number, height: number): number {
    const t = Math.min(1, progress / land);
    return height * (1 - t * t);
}

/**
 * The ways the player can come into the view when the skin library opens. They start outside the view or hidden and end
 * in the idle pose.
 */
export const ENTRANCE_GESTURES: IdleGesture[] = [
    {
        id: 'walkInLeft', duration: 2.6, apply: (p, s, {parts, model}) => {
            const walking = 1 - smooth((p - 0.62) / 0.12);
            slide(model, -OUTSIDE * (1 - smooth(p / 0.72)));
            walkCycle(parts, s, walking);
            model.rotation.y += FACE_RIGHT * (1 - smooth((p - 0.7) / 0.25));
            parts.head.rotation.y -= 0.4 * arc((p - 0.72) / 0.28);
        }
    },
    {
        id: 'stumbleInRight', duration: 2.8, apply: (p, s, {parts, model}) => {
            const walking = 1 - smooth((p - 0.45) / 0.1);
            slide(model, OUTSIDE * (1 - smooth(p / 0.55)));
            walkCycle(parts, s * 1.2, walking);
            model.rotation.y += FACE_LEFT * (1 - smooth((p - 0.72) / 0.22));
            const trip = arc((p - 0.42) / 0.3);
            model.rotation.x += 0.45 * trip;
            model.position.y -= 1.5 * trip;
            parts.rightArm.rotation.z -= 1.6 * trip + Math.sin(s * 20) * 0.4 * trip;
            parts.leftArm.rotation.z += 1.6 * trip + Math.cos(s * 20) * 0.4 * trip;
            parts.rightLeg.rotation.x -= 0.7 * trip;
            parts.head.rotation.x -= 0.4 * trip;
            parts.head.rotation.y += Math.sin(s * 14) * 0.3 * arc((p - 0.75) / 0.2);
        }
    },
    {
        id: 'fallAndGetUp', duration: 3, apply: (p, s, {parts, model}) => {
            model.position.y += fall(p, 0.2, 48);
            const down = smooth((p - 0.2) / 0.06) * (1 - smooth((p - 0.55) / 0.3));
            model.rotation.x += 1.2 * down;
            model.position.y -= 6 * down;
            model.position.z += 5 * down;
            parts.rightArm.rotation.x -= 1.4 * down;
            parts.leftArm.rotation.x -= 1.4 * down;
            parts.head.rotation.x -= 0.5 * down;
            parts.rightLeg.rotation.x += 0.6 * down;
            const dizzy = arc((p - 0.8) / 0.2);
            parts.head.rotation.y += Math.sin(s * 16) * 0.3 * dizzy;
            parts.head.rotation.z += Math.sin(s * 9) * 0.15 * dizzy;
        }
    },
    {
        id: 'superheroLanding', duration: 2.6, apply: (p, _s, {parts, model}) => {
            model.position.y += fall(p, 0.25, 48);
            const kneel = smooth((p - 0.25) / 0.04) * (1 - smooth((p - 0.65) / 0.25));
            const falling = 1 - smooth((p - 0.22) / 0.05);
            model.position.y -= 5 * kneel;
            model.rotation.x += 0.35 * kneel;
            parts.rightLeg.rotation.x -= 1.5 * kneel;
            parts.leftLeg.rotation.x += 0.9 * kneel;
            parts.leftArm.rotation.x -= 0.6 * kneel;
            parts.rightArm.rotation.x += 0.5 * kneel;
            parts.rightArm.rotation.z -= 0.6 * kneel;
            parts.head.rotation.x -= 0.4 * kneel;
            parts.rightArm.rotation.z -= 2.6 * falling;
            parts.leftArm.rotation.z += 2.6 * falling;
        }
    },
    {
        id: 'emergeFromGround', duration: 3.4, apply: (p, s, {parts, model}) => {
            const rise = smooth(p / 0.7);
            const shaking = 1 - smooth((p - 0.55) / 0.2);
            model.position.y -= 38 * (1 - rise);
            model.position.x += Math.sin(s * 30) * 0.4 * shaking;
            model.rotation.x += 0.25 * shaking;
            parts.head.rotation.x += 0.45 * shaking;
            const claw = arc(p / 0.75);
            parts.rightArm.rotation.x -= 2.6 * claw;
            parts.leftArm.rotation.x -= 2.6 * claw;
            parts.rightArm.rotation.z += Math.sin(s * 6) * 0.3 * claw;
            parts.leftArm.rotation.z -= Math.sin(s * 6 + 1) * 0.3 * claw;
            parts.head.rotation.x -= 0.35 * arc((p - 0.72) / 0.28);
        }
    },
    {
        id: 'beamIn', duration: 2, apply: (p, _s, {parts, model}) => {
            const grow = smooth(p / 0.55);
            model.scale.setScalar(Math.max(0.0001, grow));
            model.rotation.y += Math.PI * 4 * (1 - grow);
            model.position.y += 6 * (1 - grow);
            const pose = arc((p - 0.5) / 0.5);
            parts.rightArm.rotation.z -= 0.5 * pose;
            parts.leftArm.rotation.z += 0.5 * pose;
        }
    },
    {
        id: 'peekAndHop', duration: 3, apply: (p, _s, {parts, model}) => {
            const hop = smooth((p - 0.5) / 0.3);
            slide(model, 21 * (1 - hop));
            model.position.y += 6 * arc((p - 0.5) / 0.3);
            const peek = smooth(p / 0.2) * (1 - smooth((p - 0.45) / 0.1));
            model.rotation.z += 0.45 * peek;
            parts.head.rotation.y -= 0.5 * peek;
            parts.head.rotation.z += 0.2 * peek;
            const air = arc((p - 0.5) / 0.3);
            parts.rightArm.rotation.z -= 1.2 * air;
            parts.leftArm.rotation.z += 1.2 * air;
        }
    },
    {
        id: 'bounceUp', duration: 2, apply: (p, _s, {parts, model}) => {
            const height = p < 0.55 ? -40 + 52 * Math.sin(p / 0.55 * Math.PI / 2) : 12 * (1 - smooth((p - 0.55) / 0.3));
            model.position.y += height;
            const landing = arc((p - 0.82) / 0.18);
            model.position.y -= 1.2 * landing;
            const spread = arc(p / 0.85);
            parts.rightArm.rotation.z -= 2.2 * spread;
            parts.leftArm.rotation.z += 2.2 * spread;
            model.rotation.y += Math.PI * 2 * smooth((p - 0.3) / 0.4);
        }
    }
];

/** The shortest and longest pause between two gestures, in seconds. */
export const GESTURE_PAUSE: [number, number] = [10, 30];
