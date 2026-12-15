import type {Object3D} from "three";
import type {PartId, Vec3} from "./types.ts";
import type {ParticleOptions} from "./particles.ts";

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
    /** Particles and other effects at fixed moments of the gesture. */
    effects?: GestureEffect[];
    /** The season the gesture belongs to, it is only picked by chance in that season. */
    season?: Season;
    /** The holiday the gesture belongs to, it is only picked by chance around that day. */
    holiday?: Holiday;
    /** Something the player wears on the head during the gesture. */
    accessory?: Accessory;
    /** How likely the player wears the {@link accessory}, from 0 to 1, always if not set. */
    accessoryChance?: number;
    /** How much further the camera moves back during the gesture, `0.5` shows half as much again. */
    zoomOut?: number;
}

/** Things the player can wear on the head during a gesture. */
export type Accessory = 'santaHat' | 'pumpkin';

/** What an effect of a gesture can do. */
export interface EffectContext {
    /** Adds a particle, positions in model pixels of the scene. */
    spawn(options: ParticleOptions): void;
    /** @returns where a point of a part is now, the point given in model pixels of the standing player */
    point(part: PartId, x: number, y: number, z: number): Vec3;
}

/** Something that happens at a moment of a gesture, once or repeatedly. */
export interface GestureEffect {
    /** When it happens first, as progress from 0 to 1. */
    at: number;
    /** Until when it repeats, as progress, together with {@link every}. */
    until?: number;
    /** How many seconds lie between two repetitions. */
    every?: number;
    /**
     * Runs the effect.
     *
     * @param seconds the seconds since the gesture started
     */
    run(fx: EffectContext, seconds: number): void;
}

/** The holidays with their own gestures. */
export type Holiday = 'nicholas' | 'christmas' | 'newYear' | 'valentine' | 'easter' | 'halloween';

/**
 * @returns Easter Sunday of a year in the Gregorian calendar (anonymous Gregorian algorithm)
 */
export function easterSunday(year: number): Date {
    const a = year % 19;
    const b = Math.floor(year / 100);
    const c = year % 100;
    const d = Math.floor(b / 4);
    const e = b % 4;
    const f = Math.floor((b + 8) / 25);
    const g = Math.floor((b - f + 1) / 3);
    const h = (19 * a + b - d - g + 15) % 30;
    const i = Math.floor(c / 4);
    const k = c % 4;
    const l = (32 + 2 * e + 2 * i - h - k) % 7;
    const m = Math.floor((a + 11 * h + 22 * l) / 451);
    const month = Math.floor((h + l - 7 * m + 114) / 31);
    const day = ((h + l - 7 * m + 114) % 31) + 1;
    return new Date(year, month - 1, day);
}

/**
 * @returns the holiday around a date, `null` on other days: St. Nicholas (5th and 6th of December), Christmas (20th to
 * 26th of December), New Year (31st of December and 1st of January), Valentine's Day, Easter (Good Friday to Easter
 * Monday) and Halloween (24th of October to 1st of November)
 */
export function holidayOf(date: Date): Holiday | null {
    const month = date.getMonth();
    const day = date.getDate();
    if (month === 11 && (day === 5 || day === 6)) {
        return 'nicholas';
    }
    if (month === 11 && day >= 20 && day <= 26) {
        return 'christmas';
    }
    if ((month === 11 && day === 31) || (month === 0 && day === 1)) {
        return 'newYear';
    }
    if (month === 1 && day === 14) {
        return 'valentine';
    }
    if ((month === 9 && day >= 24) || (month === 10 && day === 1)) {
        return 'halloween';
    }
    const easter = easterSunday(date.getFullYear());
    const today = new Date(date.getFullYear(), month, day).getTime();
    const distance = Math.round((today - easter.getTime()) / 86400000);
    if (distance >= -2 && distance <= 1) {
        return 'easter';
    }
    return null;
}

/** The seasons of the year, each has its own gestures. */
export type Season = 'winter' | 'spring' | 'summer' | 'autumn';

/**
 * @returns the season of a date on the northern half of the earth: winter from December to February and so on
 */
export function seasonOf(date: Date): Season {
    const month = date.getMonth();
    if (month === 11 || month <= 1) {
        return 'winter';
    }
    if (month <= 4) {
        return 'spring';
    }
    if (month <= 7) {
        return 'summer';
    }
    return 'autumn';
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


/** Colours of sparkles. */
const SPARKLE = [0xfff3a0, 0xffffff, 0x9fe8ff];
/** Colours of dust. */
const DUST = [0xb8ab94, 0x9c8f7a, 0xd2c6ae];
/** Colours of earth and stone. */
const DIRT = [0x5b4330, 0x3c2e22, 0x6f6f6f];
/** Colours of music notes. */
const NOTES = [0x7b5cff, 0xff5fa2, 0x4fc3f7];
/** Colours of confetti. */
const CONFETTI = [0xff4d4d, 0xffd93d, 0x4dd9ff, 0x7cff6b, 0xff7ae0];
/** Colours of autumn leaves. */
const LEAVES = [0xd9822b, 0xb5521e, 0xe0b23a, 0x8f3a18];
/** Pairs of wing colours of butterflies, one pair is picked by chance. */
const BUTTERFLY_COLORS: [number, number][] = [
    [0xffa53d, 0xff7b2e], [0x4fa3ff, 0x2b6fd6], [0xffe14d, 0xf2b705], [0xf06bff, 0xb03fd1],
    [0xffffff, 0xd8d8d8], [0x7cff6b, 0x3fbf35], [0xff4d4d, 0x1d1d1d], [0x9fe8ff, 0xffffff]
];
/** Colours of blossom petals. */
const PETALS = [0xf4a7c6, 0xffffff, 0xf9cde0];

/**
 * @returns a random number between `min` and `max`
 */
function between(min: number, max: number): number {
    return min + Math.random() * (max - min);
}

/**
 * @returns a random entry of a list
 */
function pick<T>(values: T[]): T {
    return values[Math.floor(Math.random() * values.length)]!;
}

/**
 * @returns where the feet of the player are now
 */
function feet(fx: EffectContext): Vec3[] {
    return [fx.point('rightLeg', -2, 0.3, 0), fx.point('leftLeg', 2, 0.3, 0)];
}

/**
 * Lets dust puff up around points on the ground.
 *
 * @param strength 1 for a normal landing, more for a hard one
 */
function dust(fx: EffectContext, points: Vec3[], count: number, strength: number): void {
    for (const point of points) {
        for (let i = 0; i < count; i++) {
            const angle = Math.random() * Math.PI * 2;
            const speed = between(6, 14) * strength;
            fx.spawn({
                position: [point[0], point[1], point[2]],
                velocity: [Math.cos(angle) * speed, between(2, 6) * strength, Math.sin(angle) * speed],
                gravity: 14, drag: 0.92, life: between(0.4, 0.8), size: between(0.5, 1) * Math.min(1.6, strength), color: pick(DUST)
            });
        }
    }
}

/**
 * Sprays small glowing cubes in all directions.
 */
function sparkles(fx: EffectContext, center: Vec3, count: number, colors: number[]): void {
    for (let i = 0; i < count; i++) {
        const angle = Math.random() * Math.PI * 2;
        const lift = between(-0.4, 1);
        const speed = between(5, 11);
        fx.spawn({
            position: [center[0], center[1], center[2]],
            velocity: [Math.cos(angle) * speed, lift * speed, Math.sin(angle) * speed],
            drag: 0.95, life: between(0.5, 0.9), size: between(0.3, 0.6), color: pick(colors), spin: 6
        });
    }
}

/**
 * Lets stars circle around the head, like after a bump.
 */
function dizzyStars(fx: EffectContext, seconds: number): void {
    const center = fx.point('head', 0, 33, 0);
    for (let i = 0; i < 3; i++) {
        const offset = i * Math.PI * 2 / 3;
        fx.spawn({
            position: center, life: seconds, size: 0.8, color: 0xffe14d, spin: 5,
            path: age => [center[0] + Math.cos(offset + age * 5) * 4.5, center[1] + Math.sin(age * 7 + offset) * 0.6, center[2] + Math.sin(offset + age * 5) * 4.5]
        });
    }
}

/**
 * Lets a few things fall slowly and swaying from above the player, like snowflakes or leaves.
 */
function fallFromAbove(fx: EffectContext, count: number, colors: number[], size: number, speed: number, drift: number): void {
    const base = fx.point('body', 0, 0, 0);
    for (let i = 0; i < count; i++) {
        const start: Vec3 = [base[0] + between(-14, 14), base[1] + between(36, 44), base[2] + between(-10, 10)];
        const phase = Math.random() * Math.PI * 2;
        fx.spawn({
            position: start, life: 44 / speed, size: between(size * 0.7, size * 1.2), color: pick(colors), spin: 2,
            path: age => [start[0] + Math.sin(age * 2 + phase) * 1.5 + drift * age, start[1] - speed * age, start[2] + Math.cos(age * 1.7 + phase) * 1.2]
        });
    }
}

/**
 * Throws a thing along an arc from one point to another.
 *
 * @param seconds how long the flight takes
 */
function throwAlong(fx: EffectContext, from: Vec3, to: Vec3, seconds: number, color: number, size: number): void {
    fx.spawn({
        position: from, life: seconds, size, color, spin: 8, shrink: false,
        path: age => {
            const t = age / seconds;
            return [from[0] + (to[0] - from[0]) * t, from[1] + (to[1] - from[1]) * t + Math.sin(t * Math.PI) * 4, from[2] + (to[2] - from[2]) * t];
        }
    });
}

/**
 * @returns a point outside the view on the left (negative) or right side, at a height
 */
function beside(fx: EffectContext, offset: number, height: number): Vec3 {
    const base = fx.point('body', 0, 0, 0);
    return [base[0] - SCREEN_LEFT[0] * offset, base[1] + height, base[2] - SCREEN_LEFT[1] * offset];
}


/** The pixels of the digits, 3 wide and 5 high. */
const DIGITS: Record<string, string[]> = {
    '0': ['###', '#.#', '#.#', '#.#', '###'], '1': ['.#.', '##.', '.#.', '.#.', '###'], '2': ['###', '..#', '###', '#..', '###'],
    '3': ['###', '..#', '.##', '..#', '###'], '4': ['#.#', '#.#', '###', '..#', '..#'], '5': ['###', '#..', '###', '..#', '###'],
    '6': ['###', '#..', '###', '#.#', '###'], '7': ['###', '..#', '.#.', '.#.', '.#.'], '8': ['###', '#.#', '###', '#.#', '###'],
    '9': ['###', '#.#', '###', '..#', '###'],
    'G': ['###', '#..', '#.#', '#.#', '###'], 'O': ['###', '#.#', '#.#', '#.#', '###'], 'P': ['###', '#.#', '###', '#..', '#..']
};

/** A box of a small model held by or fixed to a part, in the coordinates of that part. */
interface HeldPiece {
    /** The centre, in model pixels of the standing player. */
    center: Vec3;
    size: Vec3;
    color: number;
}

/**
 * @returns a rotation as Euler angles (XYZ order) that turns the axes x, y and z onto the given axes
 */
function eulerFromAxes(x: Vec3, y: Vec3, z: Vec3): Vec3 {
    const m13 = z[0];
    const pitch = Math.asin(Math.min(1, Math.max(-1, m13)));
    if (Math.abs(m13) < 0.9999) {
        return [Math.atan2(-z[1], z[2]), pitch, Math.atan2(-y[0], x[0])];
    }
    return [Math.atan2(y[2], y[1]), pitch, 0];
}

/**
 * Shows a small model fixed to a part, so it moves and turns with it, for example a gun in the hand or a sign in front
 * of the body.
 */
function holdModel(fx: EffectContext, part: PartId, life: number, pieces: HeldPiece[]): void {
    const axes = (): { origin: Vec3, x: Vec3, y: Vec3, z: Vec3 } => {
        const origin = fx.point(part, 0, 0, 0);
        const along = (point: Vec3): Vec3 => [point[0] - origin[0], point[1] - origin[1], point[2] - origin[2]];
        return {origin, x: along(fx.point(part, 1, 0, 0)), y: along(fx.point(part, 0, 1, 0)), z: along(fx.point(part, 0, 0, 1))};
    };
    for (const piece of pieces) {
        const place = (): Vec3 => {
            const {origin, x, y, z} = axes();
            const [a, b, c] = piece.center;
            return [origin[0] + x[0] * a + y[0] * b + z[0] * c, origin[1] + x[1] * a + y[1] * b + z[1] * c, origin[2] + x[2] * a + y[2] * b + z[2] * c];
        };
        fx.spawn({
            position: place(), life, size: piece.size, color: piece.color, shrink: false,
            path: place,
            orient: () => {
                const {x, y, z} = axes();
                return eulerFromAxes(x, y, z);
            }
        });
    }
}

/**
 * @returns the boxes of a text from {@link DIGITS} on a plane facing the front of a part
 *
 * @param center the middle of the text, in model pixels of the standing player
 */
function textPieces(text: string, pixel: number, color: number, center: Vec3): HeldPiece[] {
    const pieces: HeldPiece[] = [];
    const width = text.length * 4 - 1;
    [...text].forEach((character, index) => {
        (DIGITS[character] ?? []).forEach((row, y) => {
            [...row].forEach((value, x) => {
                if (value === '#') {
                    pieces.push({center: [center[0] + (index * 4 + x - (width - 1) / 2) * pixel, center[1] + (2 - y) * pixel, center[2]], size: [pixel, pixel, pixel * 0.6], color});
                }
            });
        });
    });
    return pieces;
}


/**
 * Writes digits from cubes, facing the front of the player.
 *
 * @param anchor where the middle of the text is at the moment, called every frame
 * @param lift how far above the anchor the text floats
 */
function pixelText(fx: EffectContext, text: string, life: number, pixel: number, color: number, anchor: () => Vec3, lift: number): void {
    const width = text.length * 4 - 1;
    [...text].forEach((character, index) => {
        const rows = DIGITS[character];
        if (!rows) {
            return;
        }
        rows.forEach((row, y) => {
            [...row].forEach((value, x) => {
                if (value !== '#') {
                    return;
                }
                const across = (index * 4 + x - (width - 1) / 2) * pixel;
                const up = (2 - y) * pixel + lift;
                const start = anchor();
                fx.spawn({
                    position: [start[0] + across, start[1] + up, start[2]], life, size: pixel, color, rotation: [0, 0, 0], shrink: false,
                    path: () => {
                        const point = anchor();
                        return [point[0] + across, point[1] + up, point[2]];
                    }
                });
            });
        });
    });
}

/**
 * Lets a camera flash go off in front of the player.
 */
function cameraFlash(fx: EffectContext): void {
    const front = fx.point('head', 0, 30, 18);
    for (let i = 0; i < 22; i++) {
        const angle = Math.random() * Math.PI * 2;
        const speed = between(8, 16);
        fx.spawn({position: front, velocity: [Math.cos(angle) * speed, Math.sin(angle) * speed, between(-2, 2)], drag: 0.97, life: 0.25, size: between(0.6, 1.2), color: 0xffffff});
    }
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
        id: 'jump', duration: 1.1, apply: (p, _s, {parts, model}) => {
            const crouch = arc(p / 0.28);
            const height = arc((p - 0.22) / 0.55);
            const land = arc((p - 0.77) / 0.23);
            model.position.y += 4.5 * height - 1.2 * crouch - 0.9 * land;
            model.rotation.x += 0.12 * crouch + 0.08 * land;
            parts.head.rotation.x += 0.15 * crouch - 0.15 * height;
            parts.rightArm.rotation.x += 0.6 * crouch;
            parts.leftArm.rotation.x += 0.6 * crouch;
            parts.rightArm.rotation.z -= 0.7 * height;
            parts.leftArm.rotation.z += 0.7 * height;
            parts.rightLeg.rotation.x -= 0.35 * height;
            parts.leftLeg.rotation.x += 0.25 * height;
        },
        effects: [
            {at: 0.24, run: fx => dust(fx, feet(fx), 5, 0.7)},
            {at: 0.77, run: fx => dust(fx, feet(fx), 8, 1)}
        ]
    },
    {
        id: 'doubleHop', duration: 1.4, apply: (p, _s, {parts, model}) => {
            const hop = p < 0.5 ? arc(p / 0.5) : arc((p - 0.5) / 0.5);
            const squash = arc((p - 0.42) / 0.16) + arc((p - 0.9) / 0.1);
            model.position.y += 2.4 * hop - 0.5 * squash;
            parts.rightArm.rotation.z -= 0.35 * hop;
            parts.leftArm.rotation.z += 0.35 * hop;
            parts.head.rotation.x -= 0.1 * hop;
        },
        effects: [
            {at: 0.5, run: fx => dust(fx, feet(fx), 4, 0.6)},
            {at: 0.97, run: fx => dust(fx, feet(fx), 4, 0.6)}
        ]
    },
    {
        id: 'spin', duration: 1.6, apply: (p, _s, {parts, model}) => {
            model.rotation.y += Math.PI * 2 * smooth(p);
            model.position.y += 1.5 * arc(p);
            parts.rightArm.rotation.z -= 0.6 * arc(p);
            parts.leftArm.rotation.z += 0.6 * arc(p);
        },
        effects: [{at: 0.45, run: fx => sparkles(fx, fx.point('body', 0, 18, 0), 12, SPARKLE)}]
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
        id: 'kick', duration: 1.2, apply: (p, _s, {parts, model}) => {
            const wind = arc(p / 0.35);
            const kick = arc((p - 0.25) / 0.6);
            parts.rightLeg.rotation.x += 0.45 * wind - 1.2 * kick;
            parts.rightArm.rotation.x += 0.5 * kick - 0.2 * wind;
            parts.leftArm.rotation.x -= 0.5 * kick;
            parts.leftArm.rotation.z += 0.3 * kick;
            model.rotation.x -= 0.08 * kick;
        },
        effects: [{at: 0.45, run: fx => dust(fx, [fx.point('rightLeg', -2, 0, 3)], 6, 0.8)}]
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
    },
    {
        id: 'backflip', duration: 1.7, apply: (p, _s, {parts, model}) => {
            const crouch = arc(p / 0.26);
            const air = (p - 0.2) / 0.6;
            const flight = arc(air);
            const turn = -Math.PI * 2 * smooth(air);
            const land = arc((p - 0.8) / 0.2);
            const pivot = 14;
            model.rotation.x += turn + 0.15 * crouch + 0.1 * land;
            model.position.y += 7 * flight + pivot * (1 - Math.cos(turn)) - 1.4 * crouch - 1 * land;
            model.position.z -= pivot * Math.sin(turn);
            parts.rightArm.rotation.x += 0.7 * crouch;
            parts.leftArm.rotation.x += 0.7 * crouch;
            parts.rightArm.rotation.z -= 2.6 * flight;
            parts.leftArm.rotation.z += 2.6 * flight;
            parts.rightLeg.rotation.x -= 0.8 * flight;
            parts.leftLeg.rotation.x -= 0.8 * flight;
            parts.head.rotation.x -= 0.3 * flight;
        },
        effects: [
            {at: 0.22, run: fx => dust(fx, feet(fx), 6, 0.8)},
            {at: 0.8, run: fx => dust(fx, feet(fx), 10, 1.2)}
        ]
    },
    {
        id: 'sixSeven', duration: 2.8, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.1);
            const beat = Math.sin(s * 9);
            parts.rightArm.rotation.x -= (1.25 + beat * 0.45) * e;
            parts.leftArm.rotation.x -= (1.25 - beat * 0.45) * e;
            parts.rightArm.rotation.z += 0.2 * e;
            parts.leftArm.rotation.z -= 0.2 * e;
            parts.head.rotation.z += beat * 0.12 * e;
            parts.head.rotation.y += Math.sin(s * 4.5) * 0.15 * e;
            model.position.y += Math.abs(Math.cos(s * 9)) * 0.5 * e;
        },
        effects: [{at: 0.12, run: (fx, s) => {
            const life = 0.84 * 2.8 - s;
            pixelText(fx, '6', life, 0.45, 0xffffff, () => fx.point('rightArm', -6, 9, 2), 3.5);
            pixelText(fx, '7', life, 0.45, 0xffe14d, () => fx.point('leftArm', 6, 9, 2), 3.5);
        }}]
    },
    {
        id: 'mugShot', duration: 4.4, apply: (p, s, {parts, model}) => {
            const hold = envelope(p, 0.1);
            parts.rightArm.rotation.x -= 0.95 * hold;
            parts.leftArm.rotation.x -= 0.95 * hold;
            parts.rightArm.rotation.z += 0.45 * hold;
            parts.leftArm.rotation.z -= 0.45 * hold;
            parts.head.rotation.x += 0.06 * hold;
            const profile = smooth((p - 0.42) / 0.06) * (1 - smooth((p - 0.68) / 0.06));
            model.rotation.y -= Math.PI / 2 * profile;
            parts.head.rotation.z += Math.sin(s * 0.8) * 0.03 * hold;
        },
        effects: [
            {at: 0.04, run: (fx, s) => {
                const life = 0.94 * 4.4 - s;
                const base = fx.point('body', 0, 0, 0);
                for (let height = 4; height <= 36; height += 4) {
                    const line: Vec3 = [base[0], base[1] + height, base[2] - 7];
                    fx.spawn({position: line, life, size: [height % 8 === 0 ? 16 : 12, 0.25, 0.2], color: height % 8 === 0 ? 0xbfbfbf : 0x8a8a8a, rotation: [0, 0, 0], path: () => line});
                }
                holdModel(fx, 'body', life, [
                    {center: [0, 13, 5.4], size: [8, 4.2, 0.4], color: 0x1d1d1f},
                    {center: [0, 13, 5.15], size: [8.4, 4.6, 0.2], color: 0xd9d9d9},
                    ...textPieces('GOP', 0.42, 0xffffff, [0, 13, 5.7])
                ]);
            }},
            {at: 0.25, run: fx => cameraFlash(fx)},
            {at: 0.56, run: fx => cameraFlash(fx)}
        ]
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
        id: 'fallAndGetUp', duration: 3.4, apply: (p, s, {parts, model}) => {
            model.position.y += fall(p, 0.18, 48);
            const falling = 1 - smooth((p - 0.15) / 0.04);
            parts.rightArm.rotation.z -= 2.4 * falling + Math.sin(s * 22) * 0.3 * falling;
            parts.leftArm.rotation.z += 2.4 * falling + Math.cos(s * 22) * 0.3 * falling;
            parts.rightLeg.rotation.x += Math.sin(s * 18) * 0.4 * falling;
            parts.leftLeg.rotation.x -= Math.sin(s * 18) * 0.4 * falling;
            const slump = smooth((p - 0.18) / 0.05) * (1 - smooth((p - 0.5) / 0.25));
            model.position.y -= 4 * slump;
            model.rotation.x += 0.4 * slump;
            model.rotation.z += 0.25 * slump;
            parts.head.rotation.x += 0.55 * slump;
            parts.rightArm.rotation.x -= 0.9 * slump;
            parts.leftArm.rotation.x -= 0.5 * slump;
            parts.leftArm.rotation.z += 0.3 * slump;
            parts.rightLeg.rotation.x -= 0.7 * slump;
            parts.leftLeg.rotation.x += 0.5 * slump;
            parts.leftLeg.rotation.z += 0.2 * slump;
            const dizzy = arc((p - 0.62) / 0.38);
            model.rotation.z += Math.sin(s * 7) * 0.08 * dizzy;
            parts.head.rotation.y += Math.sin(s * 11) * 0.35 * dizzy;
            parts.head.rotation.z += Math.sin(s * 6) * 0.18 * dizzy;
            parts.rightArm.rotation.x -= 2.2 * arc((p - 0.68) / 0.3);
            parts.rightArm.rotation.z += 0.5 * arc((p - 0.68) / 0.3);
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
    },
    {
        id: 'moonwalk', duration: 4, apply: (p, s, {parts, model}) => {
            const gliding = 1 - smooth((p - 0.56) / 0.08);
            slide(model, OUTSIDE * (1 - smooth(p / 0.62)));
            const step = Math.sin(s * 5);
            parts.rightLeg.rotation.x += Math.max(0, step) * 0.35 * gliding;
            parts.leftLeg.rotation.x += Math.max(0, -step) * 0.35 * gliding;
            model.position.y += Math.abs(step) * 0.25 * gliding;
            model.rotation.x -= 0.05 * gliding;
            parts.rightArm.rotation.x += step * 0.2 * gliding;
            parts.leftArm.rotation.x -= step * 0.2 * gliding;
            const spin = smooth((p - 0.6) / 0.16);
            model.rotation.y += FACE_RIGHT * (1 - spin) + Math.PI * 2 * spin;
            const pose = arc((p - 0.74) / 0.26);
            parts.rightArm.rotation.x -= 2.5 * pose;
            parts.rightArm.rotation.z += 0.7 * pose;
            parts.leftLeg.rotation.z += 0.25 * pose;
            parts.leftLeg.rotation.x -= 0.15 * pose;
            model.rotation.z -= 0.06 * pose;
        },
        effects: [{at: 0.74, run: fx => sparkles(fx, fx.point('head', -3, 33, 0), 6, SPARKLE)}]
    },
    {
        id: 'secretAgent', zoomOut: 0.6, duration: 8, apply: (p, s, {parts, model}) => {
            const hidden = 1 - smooth((p - 0.1) / 0.02);
            const walking = smooth((p - 0.1) / 0.02) * (1 - smooth((p - 0.46) / 0.05));
            slide(model, OUTSIDE * 1.3 * (1 - smooth((p - 0.1) / 0.4)) + 60 * hidden);
            const swing = Math.sin(s * 6) * 0.35 * walking;
            parts.rightLeg.rotation.x += swing;
            parts.leftLeg.rotation.x -= swing;
            parts.leftArm.rotation.x -= swing * 0.5;
            parts.rightArm.rotation.x -= 0.15 * walking;
            model.rotation.y += FACE_LEFT * (1 - smooth((p - 0.5) / 0.05));
            const aim = smooth((p - 0.53) / 0.05) * (1 - smooth((p - 0.8) / 0.06));
            const recoil = arc((p - 0.66) / 0.04);
            model.position.y -= 1.2 * aim;
            model.rotation.y -= 0.25 * aim;
            parts.rightArm.rotation.x -= (1.55 + 0.35 * recoil) * aim;
            parts.leftArm.rotation.x -= 1.4 * aim;
            parts.leftArm.rotation.z -= 0.6 * aim;
            parts.head.rotation.y += 0.25 * aim;
            parts.rightLeg.rotation.x -= 0.3 * aim;
            parts.leftLeg.rotation.x += 0.3 * aim;
            const collar = arc((p - 0.84) / 0.12);
            parts.leftArm.rotation.x -= 2.5 * collar;
            parts.leftArm.rotation.z -= 0.45 * collar;
            parts.head.rotation.z -= 0.08 * collar;
        },
        effects: [
            {at: 0, run: fx => {
                for (let i = 0; i < 4; i++) {
                    const start = beside(fx, -48, 20);
                    const end = beside(fx, 48, 20);
                    const delay = i * 0.12;
                    fx.spawn({position: start, life: 0.75 + delay, size: 2.2, color: 0xffffff, rotation: [0, 0, 0], shrink: false, path: age => {
                        const t = Math.max(0, Math.min(1, (age - delay) / 0.75));
                        return [start[0] + (end[0] - start[0]) * t, start[1], start[2] + (end[2] - start[2]) * t];
                    }});
                }
            }},
            {at: 0.1, run: (fx, s) => {
                const life = 0.99 * 8 - s;
                const center = fx.point('body', 0, 0, 0);
                for (let i = 0; i < 40; i++) {
                    const angle = i / 40 * Math.PI * 2;
                    fx.spawn({position: center, life, size: [1.2, 0.3, 1.2], color: i % 2 === 0 ? 0xfff1c4 : 0xffe08a, rotation: [0, -angle, 0], shrink: false, path: age => {
                        const open = Math.min(1, age / 0.5);
                        const close = Math.max(0, Math.min(1, (age - (life - 0.7)) / 0.6));
                        const radius = 2 + 11 * open * (1 - close);
                        return [center[0] + Math.cos(angle) * radius, 0.15 + Math.sin(age * 3 + i) * 0.05, center[2] + Math.sin(angle) * radius];
                    }});
                }
            }},
            {at: 0.1, run: (fx, s) => holdModel(fx, 'rightArm', 0.97 * 8 - s, [
                {center: [-6, 10.4, 0], size: [0.9, 2.4, 1], color: 0x2a2a2e},
                {center: [-6, 8, 0.2], size: [0.8, 3.6, 0.9], color: 0x3a3a40},
                {center: [-6, 6.2, 0.2], size: [0.55, 1, 0.55], color: 0x1d1d1f},
                {center: [-6, 9.6, 1], size: [0.3, 0.5, 0.8], color: 0x2a2a2e}
            ])},
            {at: 0.67, run: fx => {
                const muzzle = fx.point('rightArm', -6, 5.4, 0.2);
                for (let i = 0; i < 10; i++) {
                    fx.spawn({position: muzzle, velocity: [between(-3, 3), between(-2, 3), between(6, 12)], drag: 0.9, life: 0.3, size: 0.55, color: pick([0xffd54a, 0xff8a1f, 0xffffff])});
                }
                for (let i = 0; i < 6; i++) {
                    fx.spawn({position: muzzle, velocity: [between(-1, 1), between(2, 4), between(0, 2)], drag: 0.7, life: 1.6, size: between(0.6, 1), color: pick([0xbdbdbd, 0x9e9e9e])});
                }
            }}
        ]
    }
];


/** Gestures that only come by chance in their season, see {@link seasonOf}. */
export const SEASONAL_GESTURES: IdleGesture[] = [
    {
        id: 'snowballHit', season: 'winter', duration: 3.4, apply: (p, s, {parts, model}) => {
            const hit = arc((p - 0.14) / 0.2);
            model.rotation.z -= 0.12 * hit;
            parts.head.rotation.y += 0.5 * hit;
            parts.head.rotation.z -= 0.2 * hit;
            const shake = arc((p - 0.3) / 0.15);
            parts.head.rotation.y += Math.sin(s * 30) * 0.25 * shake;
            const wind = arc((p - 0.5) / 0.3);
            const throwing = arc((p - 0.7) / 0.12);
            parts.rightArm.rotation.x -= 2.6 * wind * (1 - throwing) + 0.6 * throwing;
            parts.head.rotation.y -= 0.5 * arc((p - 0.5) / 0.45);
            model.rotation.y -= 0.35 * arc((p - 0.5) / 0.45);
        },
        effects: [
            {at: 0, run: fx => throwAlong(fx, beside(fx, -40, 34), fx.point('head', -3, 29, 1), 0.48, 0xffffff, 1.6)},
            {at: 0.14, run: fx => sparkles(fx, fx.point('head', -4, 29, 0), 16, [0xffffff, 0xe8f2ff])},
            {at: 0.72, run: fx => throwAlong(fx, fx.point('rightArm', -6, 11, 2), beside(fx, -42, 26), 0.6, 0xffffff, 1.6)}
        ]
    },
    {
        id: 'catchSnowflakes', season: 'winter', duration: 4, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.15);
            parts.head.rotation.x -= 0.5 * e;
            parts.head.rotation.y += Math.sin(s * 1.5) * 0.25 * e;
            parts.rightArm.rotation.x -= 0.9 * e;
            parts.leftArm.rotation.x -= 0.9 * e;
            parts.rightArm.rotation.z -= 0.25 * e;
            parts.leftArm.rotation.z += 0.25 * e;
        },
        effects: [{at: 0, until: 0.75, every: 0.12, run: fx => fallFromAbove(fx, 2, [0xffffff, 0xe8f2ff], 0.6, 11, 0)}]
    },
    {
        id: 'shiver', season: 'winter', duration: 3, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.12);
            const tremble = Math.sin(s * 47) * e;
            model.rotation.x += 0.14 * e;
            model.position.x += tremble * 0.25;
            model.rotation.z += Math.sin(s * 39) * 0.02 * e;
            parts.head.rotation.x += 0.28 * e + Math.sin(s * 31) * 0.05 * e;
            parts.rightArm.rotation.x -= 0.35 * e;
            parts.leftArm.rotation.x -= 0.35 * e;
            parts.rightArm.rotation.z += 0.12 * e;
            parts.leftArm.rotation.z -= 0.12 * e;
            parts.rightArm.rotation.y += Math.sin(s * 9) * 0.25 * e;
            parts.leftArm.rotation.y -= Math.sin(s * 9) * 0.25 * e;
            parts.rightLeg.rotation.z += 0.08 * e;
            parts.leftLeg.rotation.z -= 0.08 * e;
        },
        effects: [{at: 0.15, until: 0.8, every: 0.55, run: fx => {
            const mouth = fx.point('head', 0, 25.5, 4.6);
            for (let i = 0; i < 4; i++) {
                fx.spawn({position: mouth, velocity: [between(-1, 1), between(1, 2.5), between(3, 5)], drag: 0.8, life: 0.9, size: between(0.4, 0.8), color: 0xf2f6ff});
            }
        }}]
    },
    {
        id: 'unwrapGift', season: 'winter', duration: 3.2, apply: (p, s, {parts, model}) => {
            const hold = envelope(p, 0.12);
            parts.rightArm.rotation.x -= 1.1 * hold;
            parts.leftArm.rotation.x -= 1.1 * hold;
            parts.rightArm.rotation.z += 0.35 * hold;
            parts.leftArm.rotation.z -= 0.35 * hold;
            parts.head.rotation.x += 0.35 * hold * (1 - smooth((p - 0.55) / 0.1));
            parts.rightArm.rotation.x -= Math.sin(s * 18) * 0.15 * arc((p - 0.3) / 0.25);
            const joy = arc((p - 0.58) / 0.3);
            model.position.y += 2 * joy;
            parts.rightArm.rotation.z -= 1.6 * joy;
            parts.leftArm.rotation.z += 1.6 * joy;
        },
        effects: [
            {at: 0.08, run: (fx, s) => {
                const box = fx.point('body', 0, 13, 8);
                lastGift = giftModel(fx, 0.58 * 3.2 - s, () => box, 4);
            }},
            {at: 0.58, run: fx => {
                const box = fx.point('body', 0, 14, 8);
                flyingLid(fx, box, 4, lastGift);
                for (let i = 0; i < 30; i++) {
                    fx.spawn({position: box, velocity: [between(-8, 8), between(10, 20), between(-8, 8)], gravity: 22, drag: 0.6, life: between(1, 1.6), size: 0.5, color: pick(CONFETTI), spin: 9});
                }
            }}
        ]
    },
    {
        id: 'sneeze', season: 'spring', duration: 2.4, apply: (p, s, {parts, model}) => {
            const build = smooth(p / 0.5) * (1 - smooth((p - 0.52) / 0.04));
            const sneeze = arc((p - 0.5) / 0.25);
            parts.head.rotation.x -= 0.45 * build - 0.6 * sneeze;
            parts.head.rotation.x += Math.sin(s * 10) * 0.04 * build;
            model.rotation.x += 0.18 * sneeze - 0.06 * build;
            parts.rightArm.rotation.x -= 1.8 * arc((p - 0.4) / 0.4);
            parts.rightArm.rotation.z += 0.5 * arc((p - 0.4) / 0.4);
        },
        effects: [{at: 0.55, run: fx => {
            const nose = fx.point('head', 0, 26, 5);
            for (let i = 0; i < 18; i++) {
                fx.spawn({position: nose, velocity: [between(-4, 4), between(-3, 3), between(8, 16)], drag: 0.9, life: between(0.4, 0.8), size: between(0.3, 0.6), color: pick([0xf2d64b, 0xe8f0c0, 0xffffff])});
            }
        }}]
    },
    {
        id: 'butterfly', season: 'spring', duration: 4.5, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.1);
            parts.head.rotation.y += Math.sin(s * 2.2) * 0.6 * e;
            parts.head.rotation.x -= (0.25 + Math.cos(s * 4.4) * 0.15) * e;
            parts.rightArm.rotation.x -= 1.2 * arc((p - 0.65) / 0.3);
        },
        effects: [{at: 0, run: fx => {
            const head = fx.point('head', 0, 33, 0);
            const wings = pick(BUTTERFLY_COLORS);
            for (const [color, side] of [[wings[0], 1], [wings[1], -1]] as const) {
                fx.spawn({
                    position: head, life: 4.4, size: [1, 0.3, 0.8], color, shrink: true,
                    path: age => {
                        const flap = Math.abs(Math.sin(age * 22)) * 0.5 * side;
                        return [head[0] + Math.sin(age * 2.2) * 8 + flap, head[1] + Math.sin(age * 4.4) * 2 + age * 0.4, head[2] + Math.cos(age * 2.2) * 5];
                    }
                });
            }
        }}]
    },
    {
        id: 'blossomBreeze', season: 'spring', duration: 4, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.15);
            parts.head.rotation.x -= 0.35 * e;
            parts.head.rotation.z += Math.sin(s * 1.2) * 0.12 * e;
            parts.leftArm.rotation.x -= 1.3 * arc((p - 0.45) / 0.45);
            parts.leftArm.rotation.z -= 0.3 * arc((p - 0.45) / 0.45);
        },
        effects: [{at: 0, until: 0.75, every: 0.1, run: fx => fallFromAbove(fx, 2, PETALS, 0.6, 9, 6)}]
    },
    {
        id: 'fanSelf', season: 'summer', duration: 3, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.12);
            parts.rightArm.rotation.x -= 2 * e;
            parts.rightArm.rotation.z += 0.55 * e;
            parts.rightArm.rotation.y += Math.sin(s * 20) * 0.45 * e;
            parts.head.rotation.x -= 0.2 * e;
            model.rotation.z += 0.04 * e;
        },
        effects: [{at: 0.1, until: 0.85, every: 0.3, run: fx => {
            const forehead = fx.point('head', between(-3, 3), 30, 4);
            fx.spawn({position: forehead, velocity: [0, 1, 1], gravity: 26, life: 0.8, size: 0.5, color: 0x7cc4ff});
        }}]
    },
    {
        id: 'swatMosquito', season: 'summer', duration: 3.6, apply: (p, s, {parts}) => {
            const follow = envelope(p, 0.1) * (1 - smooth((p - 0.72) / 0.05));
            parts.head.rotation.y += Math.sin(s * 3.1) * 0.6 * follow;
            parts.head.rotation.x -= Math.cos(s * 4.3) * 0.2 * follow;
            const clap = arc((p - 0.66) / 0.18);
            parts.rightArm.rotation.x -= 1.6 * clap;
            parts.leftArm.rotation.x -= 1.6 * clap;
            parts.rightArm.rotation.y += 0.5 * clap;
            parts.leftArm.rotation.y -= 0.5 * clap;
        },
        effects: [
            {at: 0, run: fx => {
                const head = fx.point('head', 0, 30, 6);
                fx.spawn({position: head, life: 0.75 * 3.6, size: 0.35, color: 0x222222, shrink: false, path: age => [head[0] + Math.sin(age * 3.1) * 6, head[1] + Math.sin(age * 7) * 2, head[2] + Math.cos(age * 4.3) * 3 + 1]});
            }},
            {at: 0.75, run: fx => sparkles(fx, fx.point('body', 0, 20, 9), 8, [0x333333, 0xff4d4d])}
        ]
    },
    {
        id: 'shadeEyes', season: 'summer', duration: 3.6, apply: (p, s, {parts, model}) => {
            const shade = envelope(p, 0.15) * (1 - smooth((p - 0.62) / 0.08));
            parts.rightArm.rotation.x -= 2.45 * shade;
            parts.rightArm.rotation.z += 0.75 * shade;
            parts.head.rotation.x -= 0.2 * shade;
            parts.head.rotation.y += Math.sin(s * 1.6) * 0.45 * shade;
            model.rotation.x -= 0.05 * shade;
            const wipe = arc((p - 0.68) / 0.3);
            parts.leftArm.rotation.x -= 2.5 * wipe;
            parts.leftArm.rotation.z -= 0.6 * wipe;
            parts.leftArm.rotation.y += Math.sin(s * 8) * 0.3 * wipe;
            parts.head.rotation.x += 0.15 * wipe;
        },
        effects: [
            {at: 0.15, until: 0.6, every: 0.25, run: fx => sparkles(fx, fx.point('head', 10, 44, 6), 2, [0xffd54a, 0xfff3a0])},
            {at: 0.85, run: fx => {
                for (let i = 0; i < 4; i++) {
                    fx.spawn({position: fx.point('head', between(-4, 4), 31, 3), velocity: [between(-3, 3), 4, 1], gravity: 30, life: 0.7, size: 0.45, color: 0x7cc4ff});
                }
            }}
        ]
    },
    {
        id: 'catchLeaf', season: 'autumn', duration: 4, apply: (p, _s, {parts}) => {
            const watch = envelope(p, 0.15);
            parts.head.rotation.x -= 0.4 * watch * (1 - smooth((p - 0.55) / 0.15));
            parts.head.rotation.x += 0.3 * arc((p - 0.6) / 0.38);
            const reach = arc((p - 0.4) / 0.55);
            parts.rightArm.rotation.x -= 1.3 * reach;
            parts.head.rotation.y -= 0.3 * reach;
        },
        effects: [
            {at: 0, until: 0.6, every: 0.2, run: fx => fallFromAbove(fx, 1, LEAVES, 0.9, 8, 0)},
            {at: 0.05, run: fx => {
                const hand = fx.point('rightArm', -6, 10, 9);
                const start: Vec3 = [hand[0] + 3, hand[1] + 26, hand[2]];
                fx.spawn({position: start, life: 2.4, size: [1.4, 0.3, 1], color: 0xd9822b, spin: 1, shrink: false, path: age => {
                    const t = Math.min(1, age / 2.2);
                    return [start[0] + (hand[0] - start[0]) * t + Math.sin(age * 3) * 2 * (1 - t), start[1] + (hand[1] - start[1]) * t, start[2]];
                }});
            }}
        ]
    },
    {
        id: 'windGust', season: 'autumn', duration: 3, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.15);
            model.rotation.z += 0.1 * e;
            parts.rightArm.rotation.x -= 1.9 * e;
            parts.rightArm.rotation.z += 0.5 * e;
            parts.head.rotation.x += 0.25 * e;
            parts.leftArm.rotation.z += (0.3 + Math.sin(s * 9) * 0.1) * e;
        },
        effects: [{at: 0, until: 0.8, every: 0.06, run: fx => {
            const from = beside(fx, 30, between(4, 34));
            fx.spawn({position: from, velocity: [SCREEN_LEFT[0] * 40, between(-2, 3), SCREEN_LEFT[1] * 40 + between(-4, 4)], life: 1.6, size: between(0.6, 1), color: pick(LEAVES), spin: 7});
        }}]
    },
    {
        id: 'spooked', season: 'autumn', duration: 3.2, apply: (p, s, {parts, model}) => {
            const nervous = envelope(p, 0.1) * (1 - smooth((p - 0.5) / 0.05));
            parts.head.rotation.y += Math.sin(s * 5) * 0.5 * nervous;
            model.position.x += Math.sin(s * 30) * 0.08 * nervous;
            const scare = arc((p - 0.52) / 0.3);
            model.position.y += 3 * scare;
            parts.rightArm.rotation.z -= 2.2 * scare;
            parts.leftArm.rotation.z += 2.2 * scare;
            parts.head.rotation.x -= 0.3 * scare;
        },
        effects: [{at: 0.5, run: fx => {
            const behind = fx.point('body', 0, 18, -8);
            for (let i = 0; i < 26; i++) {
                fx.spawn({position: behind, velocity: [between(-7, 7), between(2, 12), between(-9, -2)], drag: 0.85, life: between(0.7, 1.3), size: between(0.6, 1.2), color: pick([0x3b1f4d, 0x6b3fa0, 0x1d1d1d, 0xff8a1f])});
            }
        }}]
    }
];



/** Colours of wrapping paper. */
const GIFT_PAPER = [0xd62828, 0x2a9d4b, 0x1d6fd6, 0x8e44ad, 0xf1c40f, 0xff7ae0, 0xf5f5f5, 0x14b8a6, 0xff8a1f];
/** Colours of gift ribbons. */
const GIFT_RIBBON = [0xffd700, 0xd62828, 0xffffff, 0x2a9d4b, 0xc0c0c0, 0x1d6fd6, 0x8e44ad];

/** The colours of a gift, so its lid can fly off in the same colours. */
interface GiftColors {
    paper: number;
    lid: number;
    ribbon: number;
}

/** The colours of the last gift, for the lid that flies off when it is opened. */
let lastGift: GiftColors = {paper: 0xd62828, lid: 0xb71f1f, ribbon: 0xffd700};

/**
 * @returns a colour a bit darker or lighter, for the lid of a gift
 */
function shadeColor(color: number, factor: number): number {
    const channel = (shift: number) => Math.min(255, Math.round(((color >> shift) & 0xff) * factor));
    return (channel(16) << 16) | (channel(8) << 8) | channel(0);
}

/**
 * Builds a wrapped gift from cubes: box, lid, two ribbons and a bow, in random colours.
 *
 * @param path where the centre of the gift is at an age
 * @returns the colours, for {@link flyingLid}
 */
function giftModel(fx: EffectContext, life: number, path: (age: number) => Vec3, size: number): GiftColors {
    const paper = pick(GIFT_PAPER);
    const ribbon = pick(GIFT_RIBBON.filter(color => color !== paper));
    const lid = shadeColor(paper, paper === 0xf5f5f5 ? 0.88 : 0.82);
    const part = (offset: Vec3, dimensions: Vec3, color: number, rotation: Vec3 = [0, 0, 0]) => fx.spawn({
        position: path(0), life, size: dimensions, color, rotation, shrink: false,
        path: age => {
            const center = path(age);
            return [center[0] + offset[0], center[1] + offset[1], center[2] + offset[2]];
        }
    });
    part([0, -size * 0.1, 0], [size, size * 0.8, size], paper);
    part([0, size * 0.4, 0], [size * 1.1, size * 0.25, size * 1.1], lid);
    part([0, size * 0.03, 0], [size * 1.12, size * 1.06, size * 0.22], ribbon);
    part([0, size * 0.03, 0], [size * 0.22, size * 1.06, size * 1.12], ribbon);
    part([-size * 0.2, size * 0.64, 0], [size * 0.36, size * 0.24, size * 0.2], ribbon, [0, 0, 0.55]);
    part([size * 0.2, size * 0.64, 0], [size * 0.36, size * 0.24, size * 0.2], ribbon, [0, 0, -0.55]);
    part([0, size * 0.6, 0], [size * 0.2, size * 0.2, size * 0.24], shadeColor(ribbon, 0.8));
    return {paper, lid, ribbon};
}

/**
 * Lets the lid of an opened gift fly up and away, turning, with its bow.
 */
function flyingLid(fx: EffectContext, center: Vec3, size: number, colors: GiftColors): void {
    const top: Vec3 = [center[0], center[1] + size * 0.4, center[2]];
    const velocity: Vec3 = [between(-4, 4), 16, between(1, 4)];
    fx.spawn({position: top, velocity, gravity: 30, life: 1.1, size: [size * 1.1, size * 0.25, size * 1.1], color: colors.lid, spin: 5});
    fx.spawn({position: [top[0], top[1] + size * 0.2, top[2]], velocity, gravity: 30, life: 1.1, size: [size * 0.5, size * 0.25, size * 0.3], color: colors.ribbon, spin: 5});
}

/** The pixels of a star, `#` for gold and `o` for the bright centre. */
const STAR_PIXELS = [
    '....#....',
    '....#....',
    '...#o#...',
    '#########',
    '.##ooo##.',
    '..#####..',
    '..##.##..',
    '.##...##.',
    '##.....##'
];

/**
 * Shows a flat pixel star that floats gently up and down.
 */
function pixelStar(fx: EffectContext, center: Vec3, life: number): void {
    const pixel = 0.7;
    STAR_PIXELS.forEach((row, y) => {
        [...row].forEach((value, x) => {
            if (value === '.') {
                return;
            }
            const offset: Vec3 = [(x - 4) * pixel, (4 - y) * pixel, 0];
            fx.spawn({
                position: center, life, size: pixel, color: value === 'o' ? 0xfff6b0 : 0xffc800, rotation: [0, 0, 0],
                path: age => [center[0] + offset[0], center[1] + offset[1] + Math.sin(age * 2) * 0.5, center[2] + offset[2]]
            });
        });
    });
}


/**
 * Puts a polished Nicholas boot on the ground, filled with sweets: an orange and a candy cane stick out of it.
 *
 * @param spot the point on the ground below the boot
 */
function nicholasBoot(fx: EffectContext, spot: Vec3, life: number): void {
    const part = (offset: Vec3, size: Vec3, color: number) => {
        const position: Vec3 = [spot[0] + offset[0], spot[1] + offset[1], spot[2] + offset[2]];
        fx.spawn({position, life, size, color, rotation: [0, 0, 0], path: () => position});
    };
    part([0, 0.3, 0.6], [4.4, 0.6, 7.2], 0x2b1a10);
    part([0, 1.9, 1.1], [4, 2.6, 6], 0x6b3a1f);
    part([0, 2.2, 3.6], [3.8, 2, 1.2], 0x7a4524);
    part([0, 5.2, -0.9], [4, 6.4, 4], 0x6b3a1f);
    part([0, 8.7, -0.9], [4.6, 1.2, 4.6], 0x8a5530);
    part([1.6, 3.2, 2], [0.3, 0.3, 2.5], 0xd8c8a8);
    part([0.6, 9.6, -0.4], [1.7, 1.7, 1.7], 0xf28c28);
    part([-1, 10.4, -1.6], [0.6, 3.4, 0.6], 0xffffff);
    part([-1, 9.6, -1.6], [0.65, 0.5, 0.65], 0xd62828);
    part([-1, 10.8, -1.6], [0.65, 0.5, 0.65], 0xd62828);
    part([-0.4, 12.2, -1.6], [1.6, 0.6, 0.6], 0xffffff);
    part([0.3, 11.8, -1.6], [0.6, 0.9, 0.6], 0xd62828);
}

/** Colours of sweets. */
const CANDY = [0xff3b3b, 0xffffff, 0x3bd16f, 0xffd93d];
/** Pastel colours of Easter eggs. */
const EGGS = [0xffb3c7, 0xa8e6ff, 0xfff3a0, 0xb8f5b0, 0xd9b8ff];
/** Colours of hearts. */
const HEARTS = [0xff3b6b, 0xff7aa2, 0xe0144c];

/**
 * Shoots a rocket from the feet up to a point and lets it burst there after `rise` seconds.
 */
function rocket(fx: EffectContext, offset: number, height: number, rise: number): void {
    const ground = beside(fx, offset * 0.3, 2);
    const top = beside(fx, offset, height);
    fx.spawn({position: ground, life: rise, size: 0.6, color: 0xfff3a0, shrink: false, path: age => {
        const t = age / rise;
        return [ground[0] + (top[0] - ground[0]) * t, ground[1] + (top[1] - ground[1]) * (1 - (1 - t) * (1 - t)), ground[2] + (top[2] - ground[2]) * t];
    }});
}

/**
 * Lets a firework burst at a point beside the player.
 */
function burstAt(fx: EffectContext, offset: number, height: number): void {
    const center = beside(fx, offset, height);
    const color = pick(CONFETTI);
    for (let i = 0; i < 28; i++) {
        const angle = Math.random() * Math.PI * 2;
        const lift = between(-1, 1);
        const speed = between(10, 16);
        const flat = Math.sqrt(1 - lift * lift);
        fx.spawn({position: center, velocity: [Math.cos(angle) * flat * speed, lift * speed, Math.sin(angle) * flat * speed], gravity: 8, drag: 0.85, life: between(0.8, 1.3), size: 0.5, color: Math.random() < 0.8 ? color : 0xffffff});
    }
}

/**
 * Lets hearts float up from a point.
 */
function hearts(fx: EffectContext, from: Vec3, count: number): void {
    for (let i = 0; i < count; i++) {
        const phase = Math.random() * Math.PI * 2;
        const start: Vec3 = [from[0] + between(-2, 2), from[1], from[2] + between(-1, 1)];
        fx.spawn({position: start, life: between(1.4, 2), size: [1, 1, 0.35], color: pick(HEARTS), path: age => [start[0] + Math.sin(age * 4 + phase) * 1.2, start[1] + age * 6, start[2]]});
    }
}

/** Gestures that only come by chance around their holiday, see {@link holidayOf}. */
export const HOLIDAY_GESTURES: IdleGesture[] = [
    {
        id: 'bootSurprise', holiday: 'nicholas', accessory: 'santaHat', accessoryChance: 0.6, duration: 4.6, apply: (p, s, {parts, model}) => {
            const notice = envelope(p, 0.1) * (1 - smooth((p - 0.22) / 0.06));
            parts.head.rotation.x += 0.55 * notice;
            parts.head.rotation.y -= 0.35 * notice;
            parts.head.rotation.z += Math.sin(s * 3) * 0.1 * notice;
            const bend = arc((p - 0.2) / 0.36);
            model.rotation.x += 0.42 * bend;
            model.rotation.y -= 0.35 * bend;
            parts.head.rotation.x += 0.3 * bend;
            parts.rightArm.rotation.x -= 0.75 * bend + Math.sin(s * 14) * 0.08 * arc((p - 0.3) / 0.14);
            parts.rightArm.rotation.z -= 0.35 * bend;
            const show = arc((p - 0.5) / 0.44);
            parts.rightArm.rotation.z -= 2.6 * show;
            parts.head.rotation.x -= 0.3 * show;
            parts.head.rotation.y -= 0.2 * show;
            model.position.y += 2.2 * arc((p - 0.66) / 0.18);
            parts.leftArm.rotation.z += 0.8 * arc((p - 0.62) / 0.3);
        },
        effects: [
            {at: 0.02, run: (fx, s) => {
                const ground = fx.point('body', -9, 0, 6);
                const spot: Vec3 = [ground[0], 0, ground[2]];
                nicholasBoot(fx, spot, 0.97 * 4.6 - s);
                dust(fx, [spot], 6, 0.5);
            }},
            {at: 0.38, run: (fx, s) => {
                const ground = fx.point('body', -9, 0, 6);
                const boot: Vec3 = [ground[0], 9, ground[2] - 0.5];
                const rise = 0.5;
                giftModel(fx, 0.96 * 4.6 - s, age => {
                    if (age < rise) {
                        return [boot[0], boot[1] + age / rise * 2.5, boot[2]];
                    }
                    const hand = fx.point('rightArm', -6, 9, 0);
                    const blend = Math.min(1, (age - rise) / 0.3);
                    return [boot[0] + (hand[0] - boot[0]) * blend, boot[1] + 2.5 + (hand[1] + 1.6 - boot[1] - 2.5) * blend, boot[2] + (hand[2] - boot[2]) * blend];
                }, 2.6);
            }},
            {at: 0.7, run: fx => {
                const ground = fx.point('body', -9, 0, 6);
                const boot: Vec3 = [ground[0], 9, ground[2] - 0.5];
                for (let i = 0; i < 14; i++) {
                    fx.spawn({position: boot, velocity: [between(-5, 5), between(10, 18), between(-4, 4)], gravity: 30, life: between(1, 1.4), size: [0.6, 0.6, 1.1], color: pick(CANDY), spin: 7});
                }
            }}
        ]
    },
    {
        id: 'treatToss', holiday: 'nicholas', accessory: 'santaHat', accessoryChance: 0.6, duration: 3, apply: (p, s, {parts, model}) => {
            const toss = envelope(p, 0.12);
            parts.rightArm.rotation.x -= (1.4 + Math.sin(s * 9) * 0.6) * toss;
            parts.leftArm.rotation.x -= (1.4 - Math.sin(s * 9) * 0.6) * toss;
            model.rotation.y += Math.sin(s * 3) * 0.25 * toss;
            parts.head.rotation.y += Math.sin(s * 3) * 0.3 * toss;
        },
        effects: [{at: 0.15, until: 0.85, every: 0.18, run: fx => {
            const hand = fx.point('body', 0, 16, 6);
            fx.spawn({position: hand, velocity: [between(-10, 10), between(12, 18), between(2, 9)], gravity: 34, life: 1.2, size: [0.6, 0.6, 1.1], color: pick(CANDY), spin: 8});
        }}]
    },
    {
        id: 'jingleBells', holiday: 'christmas', accessory: 'santaHat', accessoryChance: 0.5, duration: 3.6, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.1);
            parts.rightArm.rotation.z -= 2.5 * e;
            parts.rightArm.rotation.x += Math.sin(s * 16) * 0.25 * e;
            model.position.y += Math.abs(Math.sin(s * 6)) * 0.7 * e;
            parts.head.rotation.z += Math.sin(s * 6) * 0.15 * e;
            parts.leftArm.rotation.z += Math.abs(Math.sin(s * 6)) * 0.4 * e;
        },
        effects: [
            {at: 0.1, until: 0.85, every: 0.2, run: fx => sparkles(fx, fx.point('rightArm', -6, 10, 0), 3, [0xffd700, 0xfff3a0])},
            {at: 0.1, until: 0.85, every: 0.45, run: fx => {
                fx.spawn({position: fx.point('head', between(-4, 4), 34, 0), velocity: [between(-3, 3), 7, 0], drag: 0.5, life: 1.2, size: [0.9, 1.3, 0.3], color: pick([0xd62828, 0x2a9d4b, 0xffd700])});
            }}
        ]
    },
    {
        id: 'giftForYou', holiday: 'christmas', accessory: 'santaHat', accessoryChance: 0.5, duration: 3.4, apply: (p, s, {parts, model}) => {
            const offer = envelope(p, 0.15) * (1 - smooth((p - 0.6) / 0.08));
            parts.rightArm.rotation.x -= 1.45 * offer;
            parts.leftArm.rotation.x -= 1.45 * offer;
            parts.rightArm.rotation.z += 0.3 * offer;
            parts.leftArm.rotation.z -= 0.3 * offer;
            model.rotation.x += 0.06 * offer;
            parts.head.rotation.z += Math.sin(s * 3) * 0.12 * offer;
            const cheer = arc((p - 0.62) / 0.35);
            parts.rightArm.rotation.z -= 2.2 * cheer;
            parts.leftArm.rotation.z += 2.2 * cheer;
        },
        effects: [
            {at: 0.1, run: (fx, s) => {
                const life = 0.64 * 3.4 - s;
                const start = fx.point('body', 0, 15, 9);
                const path = (age: number): Vec3 => [start[0], start[1] + Math.sin(age * 3) * 0.3, start[2] + Math.min(1, age / 0.8) * 3];
                giftModel(fx, life, path, 4.5);
            }},
            {at: 0.64, run: fx => sparkles(fx, fx.point('body', 0, 15, 12), 24, [0xffd700, 0xffffff, 0xd62828, 0x2a9d4b])}
        ]
    },
    {
        id: 'christmasStar', holiday: 'christmas', accessory: 'santaHat', accessoryChance: 0.5, duration: 3.6, apply: (p, _s, {parts}) => {
            const e = envelope(p, 0.15);
            parts.head.rotation.x -= 0.55 * e;
            parts.rightArm.rotation.x -= 2.6 * arc((p - 0.25) / 0.55);
            parts.leftArm.rotation.z += 0.3 * e;
        },
        effects: [
            {at: 0.1, run: (fx, s) => pixelStar(fx, fx.point('head', 0, 46, 2), 0.9 * 3.6 - s)},
            {at: 0.15, until: 0.85, every: 0.12, run: fx => sparkles(fx, fx.point('head', between(-3, 3), 46 + between(-3, 3), 2), 2, [0xffd700, 0xffffff])}
        ]
    },
    {
        id: 'hoHoHo', holiday: 'christmas', accessory: 'santaHat', duration: 3.4, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.12);
            const laugh = Math.abs(Math.sin(s * 9)) * e;
            parts.rightArm.rotation.x -= 0.7 * e;
            parts.leftArm.rotation.x -= 0.7 * e;
            parts.rightArm.rotation.z += 0.55 * e;
            parts.leftArm.rotation.z -= 0.55 * e;
            parts.head.rotation.x -= 0.3 * e + 0.08 * laugh;
            model.rotation.x -= 0.08 * e;
            model.position.y += 0.6 * laugh;
        },
        effects: [{at: 0.15, until: 0.85, every: 0.33, run: fx => sparkles(fx, fx.point('head', 0, 30, 5), 3, [0xffffff, 0xd62828, 0xffd700])}]
    },
    {
        id: 'pumpkinHead', holiday: 'halloween', accessory: 'pumpkin', duration: 3.8, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.12);
            parts.head.rotation.y += Math.sin(s * 1.4) * 0.5 * e;
            parts.head.rotation.z += Math.sin(s * 0.9) * 0.12 * e;
            const lurk = arc((p - 0.45) / 0.4);
            model.rotation.x += 0.18 * lurk;
            parts.rightArm.rotation.x -= 1.3 * lurk;
            parts.leftArm.rotation.x -= 1.3 * lurk;
            parts.rightArm.rotation.z -= 0.5 * lurk;
            parts.leftArm.rotation.z += 0.5 * lurk;
        },
        effects: [{at: 0.1, until: 0.88, every: 0.2, run: fx => sparkles(fx, fx.point('head', 0, 28, 5), 2, [0xff8a1f, 0x6b3fa0, 0xffc23a])}]
    },
    {
        id: 'fireworks', holiday: 'newYear', duration: 4.4, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.1);
            parts.head.rotation.x -= 0.5 * e;
            parts.head.rotation.y += Math.sin(s * 1.4) * 0.35 * e;
            const cheer = arc((p - 0.6) / 0.35);
            parts.rightArm.rotation.z -= 2.6 * cheer;
            parts.leftArm.rotation.z += 2.6 * cheer;
            model.position.y += 2 * arc((p - 0.7) / 0.2);
        },
        effects: [
            {at: 0.05, run: fx => rocket(fx, -14, 40, 0.7)},
            {at: 0.21, run: fx => burstAt(fx, -14, 40)},
            {at: 0.25, run: fx => rocket(fx, 10, 44, 0.7)},
            {at: 0.41, run: fx => burstAt(fx, 10, 44)},
            {at: 0.45, run: fx => rocket(fx, -2, 48, 0.7)},
            {at: 0.61, run: fx => burstAt(fx, -2, 48)}
        ]
    },
    {
        id: 'countdown', holiday: 'newYear', duration: 3.4, apply: (p, _s, {parts, model}) => {
            const counting = 1 - smooth((p - 0.6) / 0.05);
            parts.head.rotation.x += Math.abs(Math.sin(Math.min(1, p / 0.6) * Math.PI * 3)) * 0.3 * counting;
            parts.rightArm.rotation.x -= 1.2 * envelope(p, 0.1) * counting;
            const jump = arc((p - 0.62) / 0.3);
            model.position.y += 4 * jump;
            parts.rightArm.rotation.z -= 2.5 * jump;
            parts.leftArm.rotation.z += 2.5 * jump;
        },
        effects: [{at: 0.66, run: fx => {
            const top = fx.point('head', 0, 36, 0);
            for (let i = 0; i < 36; i++) {
                fx.spawn({position: top, velocity: [between(-10, 10), between(10, 20), between(-10, 10)], gravity: 22, drag: 0.6, life: between(1, 1.7), size: 0.5, color: pick(CONFETTI), spin: 9});
            }
        }}]
    },
    {
        id: 'heartThrow', holiday: 'valentine', duration: 3, apply: (p, _s, {parts}) => {
            const kiss = arc(p / 0.45);
            parts.rightArm.rotation.x -= 2.1 * kiss;
            parts.rightArm.rotation.z += 0.6 * kiss;
            const blow = arc((p - 0.4) / 0.35);
            parts.rightArm.rotation.x -= 1.2 * blow;
            parts.rightArm.rotation.z -= 0.4 * blow;
            parts.head.rotation.x -= 0.15 * blow;
        },
        effects: [{at: 0.45, run: fx => hearts(fx, fx.point('rightArm', -6, 10, 6), 6)}]
    },
    {
        id: 'shyBlush', holiday: 'valentine', duration: 3.2, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.2);
            parts.head.rotation.x += 0.35 * e;
            parts.head.rotation.z += Math.sin(s * 2) * 0.12 * e;
            model.rotation.y += Math.sin(s * 2) * 0.15 * e;
            parts.rightArm.rotation.x -= 0.4 * e;
            parts.leftArm.rotation.x -= 0.4 * e;
            parts.rightArm.rotation.z += 0.35 * e;
            parts.leftArm.rotation.z -= 0.35 * e;
            parts.rightLeg.rotation.z += Math.max(0, Math.sin(s * 4)) * 0.15 * e;
        },
        effects: [{at: 0.2, until: 0.8, every: 0.5, run: fx => hearts(fx, fx.point('head', 0, 34, 2), 1)}]
    },
    {
        id: 'eggHunt', holiday: 'easter', duration: 4, apply: (p, s, {parts, model}) => {
            const search = envelope(p, 0.1) * (1 - smooth((p - 0.35) / 0.08));
            parts.head.rotation.y += Math.sin(s * 3) * 0.6 * search;
            parts.head.rotation.x += 0.3 * search;
            const bend = arc((p - 0.35) / 0.3);
            model.rotation.x += 0.45 * bend;
            parts.rightArm.rotation.x -= 0.9 * bend;
            const show = arc((p - 0.6) / 0.38);
            parts.rightArm.rotation.z -= 2.5 * show;
            model.position.y += 1.5 * arc((p - 0.65) / 0.2);
        },
        effects: [
            {at: 0.38, run: (fx, s) => {
                const ground = fx.point('body', -4, 1, 6);
                const life = 0.98 * 4 - s;
                const color = pick(EGGS);
                fx.spawn({position: ground, life, size: [1.4, 1.9, 1.4], color, shrink: false, path: age => {
                    if (age < 0.5) {
                        return ground;
                    }
                    const hand = fx.point('rightArm', -6, 9, 0);
                    return [hand[0], hand[1] - 0.8, hand[2]];
                }});
            }},
            {at: 0.75, run: fx => sparkles(fx, fx.point('rightArm', -6, 8, 0), 10, [...EGGS, 0xffffff])}
        ]
    },
    {
        id: 'bunnyHop', holiday: 'easter', duration: 3, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.1);
            model.position.y += Math.abs(Math.sin(s * 7)) * 2 * e;
            parts.rightArm.rotation.x -= 1.5 * e;
            parts.leftArm.rotation.x -= 1.5 * e;
            parts.rightArm.rotation.z += 0.2 * e;
            parts.leftArm.rotation.z -= 0.2 * e;
            parts.head.rotation.z += Math.sin(s * 7) * 0.1 * e;
            model.rotation.y += Math.sin(s * 1.5) * 0.4 * e;
        },
        effects: [{at: 0.08, until: 0.9, every: 0.45, run: fx => dust(fx, feet(fx), 2, 0.5)}]
    },
    {
        id: 'eggJuggle', holiday: 'easter', duration: 3.6, apply: (p, s, {parts}) => {
            const e = envelope(p, 0.1);
            parts.rightArm.rotation.x -= (1.2 + Math.max(0, Math.sin(s * 7)) * 0.5) * e;
            parts.leftArm.rotation.x -= (1.2 + Math.max(0, -Math.sin(s * 7)) * 0.5) * e;
            parts.head.rotation.x -= 0.35 * e;
        },
        effects: [{at: 0.08, run: (fx, s) => {
            const center = fx.point('body', 0, 18, 7);
            const life = 0.88 * 3.6 - s;
            for (let i = 0; i < 3; i++) {
                const offset = i * Math.PI * 2 / 3;
                fx.spawn({position: center, life, size: [1.1, 1.5, 1.1], color: EGGS[i]!, shrink: false, path: age => {
                    const angle = offset + age * 6;
                    return [center[0] + Math.cos(angle) * 4.5, center[1] + 6 + Math.sin(angle) * 6, center[2]];
                }});
            }
        }}]
    },
    {
        id: 'ghostArms', holiday: 'halloween', accessory: 'pumpkin', accessoryChance: 0.4, duration: 3.6, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.15);
            parts.rightArm.rotation.x -= 1.5 * e;
            parts.leftArm.rotation.x -= 1.5 * e;
            parts.rightArm.rotation.z += Math.sin(s * 4) * 0.2 * e;
            parts.leftArm.rotation.z -= Math.sin(s * 4 + 1) * 0.2 * e;
            model.position.y += (1 + Math.sin(s * 3) * 0.8) * e;
            model.rotation.z += Math.sin(s * 2) * 0.06 * e;
            parts.head.rotation.z += Math.sin(s * 3) * 0.15 * e;
        },
        effects: [{at: 0.1, until: 0.85, every: 0.08, run: fx => {
            const ground = fx.point('body', between(-6, 6), 0, between(-4, 4));
            fx.spawn({position: [ground[0], ground[1] + between(0, 8), ground[2]], velocity: [between(-1, 1), between(1, 3), between(-1, 1)], drag: 0.5, life: 1.2, size: between(0.8, 1.4), color: pick([0xeeeeff, 0xcfcfe6, 0x9f9fbf])});
        }}]
    },
    {
        id: 'zombieShuffle', holiday: 'halloween', accessory: 'pumpkin', accessoryChance: 0.4, duration: 4, apply: (p, s, {parts, model}) => {
            const e = envelope(p, 0.12);
            parts.rightArm.rotation.x -= 1.55 * e;
            parts.leftArm.rotation.x -= 1.45 * e;
            parts.rightLeg.rotation.x += Math.sin(s * 3) * 0.35 * e;
            parts.leftLeg.rotation.x -= Math.sin(s * 3) * 0.35 * e;
            parts.head.rotation.z += 0.3 * e;
            parts.head.rotation.x += 0.15 * e;
            model.rotation.z += Math.sin(s * 3) * 0.05 * e;
            model.position.x += Math.sin(s * 1.5) * 1.5 * e;
        },
        effects: [{at: 0.1, until: 0.85, every: 0.25, run: fx => sparkles(fx, fx.point('head', 0, 30, 0), 2, [0x6bd16b, 0x2f7d32])}]
    },
    {
        id: 'batSwarm', holiday: 'halloween', accessory: 'pumpkin', accessoryChance: 0.4, duration: 3.6, apply: (p, s, {parts, model}) => {
            const duck = envelope(p, 0.12);
            model.rotation.x += 0.15 * duck;
            parts.rightArm.rotation.x -= 2.6 * duck;
            parts.leftArm.rotation.x -= 2.6 * duck;
            parts.rightArm.rotation.z += 0.4 * duck;
            parts.leftArm.rotation.z -= 0.4 * duck;
            parts.head.rotation.x += 0.4 * duck;
            model.position.x += Math.sin(s * 25) * 0.1 * duck;
        },
        effects: [{at: 0.05, run: (fx, s) => {
            const head = fx.point('head', 0, 34, 0);
            const life = 0.85 * 3.6 - s;
            for (let i = 0; i < 6; i++) {
                const offset = i * Math.PI / 3;
                const radius = between(5, 9);
                const speed = between(3.6, 4.6);
                fx.spawn({position: head, life, size: [1.2, 0.35, 0.6], color: i % 2 === 0 ? 0x1d1d1d : 0x3b1f4d, path: age => {
                    const angle = offset + age * speed;
                    return [head[0] + Math.cos(angle) * radius, head[1] + Math.sin(age * 9 + offset) * 1.5 + 2, head[2] + Math.sin(angle) * radius];
                }});
            }
        }}]
    }
];

/** Particles of the gestures that were defined before effects existed, by id. */
const LATER_EFFECTS: Record<string, GestureEffect[]> = {
    clap: [{at: 0.15, until: 0.85, every: 0.45, run: fx => sparkles(fx, fx.point('body', 0, 14, 9), 4, SPARKLE)}],
    dance: [{at: 0.05, until: 0.9, every: 0.32, run: fx => {
        const head = fx.point('head', between(-4, 4), 34, 0);
        fx.spawn({position: head, velocity: [between(-3, 3), 7, between(-2, 2)], drag: 0.5, life: 1.2, size: [0.9, 1.3, 0.3], color: pick(NOTES)});
    }}],
    tapFoot: [{at: 0.1, until: 0.85, every: 0.35, run: fx => dust(fx, [fx.point('rightLeg', -2, 0.3, 2)], 2, 0.4)}],
    flinch: [{at: 0.08, run: fx => {
        for (let i = 0; i < 3; i++) {
            fx.spawn({position: fx.point('head', between(-4, 4), 32, 2), velocity: [between(-3, 3), 6, 1], gravity: 30, life: 0.7, size: 0.5, color: 0x7cc4ff});
        }
    }}],
    startle: [
        {at: 0.04, run: fx => sparkles(fx, fx.point('head', 0, 36, 0), 8, [0xffe14d, 0xffffff])},
        {at: 0.52, run: fx => dust(fx, feet(fx), 4, 0.6)}
    ],
    recoil: [{at: 0.15, run: fx => dizzyStars(fx, 0.8)}],
    walkInLeft: [{at: 0, until: 0.62, every: 0.22, run: fx => dust(fx, feet(fx), 1, 0.4)}],
    stumbleInRight: [
        {at: 0, until: 0.42, every: 0.2, run: fx => dust(fx, feet(fx), 1, 0.4)},
        {at: 0.5, run: fx => dust(fx, feet(fx), 8, 1)}
    ],
    fallAndGetUp: [
        {at: 0.18, run: fx => dust(fx, feet(fx), 12, 1.5)},
        {at: 0.6, run: fx => dizzyStars(fx, 1.3)}
    ],
    superheroLanding: [{at: 0.25, run: fx => {
        dust(fx, feet(fx), 18, 2.2);
        const ground = fx.point('body', 0, 0, 0);
        for (let i = 0; i < 12; i++) {
            fx.spawn({position: ground, velocity: [between(-9, 9), between(10, 18), between(-9, 9)], gravity: 40, life: between(0.6, 1), size: between(0.6, 1.1), color: pick(DIRT), spin: 6});
        }
    }}],
    emergeFromGround: [
        {at: 0, until: 0.65, every: 0.07, run: fx => {
            const ground = fx.point('body', between(-6, 6), 0, between(-4, 4));
            fx.spawn({position: [ground[0], 0, ground[2]], velocity: [between(-5, 5), between(8, 15), between(-5, 5)], gravity: 40, life: between(0.5, 0.9), size: between(0.6, 1.2), color: pick(DIRT), spin: 5});
        }},
        {at: 0.05, until: 0.7, every: 0.14, run: fx => {
            const ground = fx.point('body', between(-7, 7), 0, between(-5, 5));
            fx.spawn({position: [ground[0], 0.5, ground[2]], velocity: [0, between(4, 8), 0], drag: 0.6, life: 1, size: 0.5, color: pick([0x0f4a50, 0x2ad5d5])});
        }}
    ],
    beamIn: [{at: 0, until: 0.6, every: 0.04, run: fx => {
        const angle = Math.random() * Math.PI * 2;
        const center = fx.point('body', 0, 0, 0);
        fx.spawn({position: [center[0] + Math.cos(angle) * 7, between(0, 30), center[2] + Math.sin(angle) * 7], velocity: [0, between(6, 12), 0], life: 0.8, size: between(0.3, 0.6), color: pick([0x9fe8ff, 0xffffff, 0x7b5cff]), spin: 6});
    }}],
    peekAndHop: [{at: 0.8, run: fx => dust(fx, feet(fx), 6, 0.9)}],
    bounceUp: [{at: 0.84, run: fx => dust(fx, feet(fx), 8, 1)}]
};

/**
 * What the player does after holding on to the mouse pointer: when it slips away, when the user gives up with Escape and
 * when the player threw it out of the view.
 */
export const GRAB_REACTIONS: { escaped: IdleGesture, kept: IdleGesture, thrown: IdleGesture } = {
    escaped: {
        id: 'pointerEscaped', duration: 2.6, apply: (p, s, {parts, model}) => {
            const lurch = arc(p / 0.25);
            const sit = smooth((p - 0.15) / 0.1) * (1 - smooth((p - 0.6) / 0.25));
            model.rotation.x += 0.35 * lurch - 0.25 * sit;
            model.position.y -= 5 * sit;
            model.position.z -= 2 * sit;
            parts.rightArm.rotation.x -= 1.6 * lurch;
            parts.leftArm.rotation.x -= 1.6 * lurch;
            parts.rightLeg.rotation.x -= 1.4 * sit;
            parts.leftLeg.rotation.x -= 1.4 * sit;
            parts.rightArm.rotation.z -= 0.6 * sit;
            parts.leftArm.rotation.z += 0.6 * sit;
            parts.head.rotation.y += Math.sin(s * 14) * 0.25 * arc((p - 0.3) / 0.35);
        },
        effects: [
            {at: 0.24, run: fx => dust(fx, feet(fx), 12, 1.3)},
            {at: 0.3, run: fx => dizzyStars(fx, 1)}
        ]
    },
    kept: {
        id: 'pointerKept', duration: 2.2, apply: (p, s, {parts, model}) => {
            const cheer = envelope(p, 0.15);
            parts.rightArm.rotation.z -= 2.7 * cheer + Math.sin(s * 12) * 0.15 * cheer;
            parts.leftArm.rotation.z += 1.2 * cheer;
            parts.head.rotation.x -= 0.25 * cheer;
            model.position.y += 1.8 * arc((p - 0.2) / 0.3) + 1.8 * arc((p - 0.5) / 0.3);
        },
        effects: [{at: 0.2, until: 0.8, every: 0.25, run: fx => sparkles(fx, fx.point('rightArm', -6, 9, 0), 4, SPARKLE)}]
    },
    thrown: {
        id: 'pointerThrown', duration: 2.6, apply: (p, s, {parts, model}) => {
            const brush = envelope(p, 0.12) * (1 - smooth((p - 0.55) / 0.1));
            const rub = Math.sin(s * 16) * 0.25 * brush;
            parts.rightArm.rotation.x -= 1.1 * brush + rub;
            parts.leftArm.rotation.x -= 1.1 * brush - rub;
            parts.rightArm.rotation.z += 0.45 * brush;
            parts.leftArm.rotation.z -= 0.45 * brush;
            parts.head.rotation.x += 0.2 * brush;
            const proud = arc((p - 0.55) / 0.42);
            parts.head.rotation.x -= 0.25 * proud;
            parts.head.rotation.y += Math.sin(s * 3) * 0.1 * proud;
            model.rotation.x -= 0.06 * proud;
            parts.rightArm.rotation.z += 0.35 * proud;
            parts.leftArm.rotation.z -= 0.35 * proud;
        },
        effects: [{at: 0.08, until: 0.5, every: 0.2, run: fx => {
            const hands = fx.point('body', 0, 13, 7);
            for (let i = 0; i < 3; i++) {
                fx.spawn({position: hands, velocity: [between(-4, 4), between(-1, 2), between(1, 4)], gravity: 10, drag: 0.8, life: 0.6, size: 0.4, color: pick(DUST)});
            }
        }}]
    }
};

/**
 * The ways the player falls over when the user turns the view too fast. Each one staggers, falls, lies there for a
 * moment and gets up again.
 */
export const SPIN_FALLS: IdleGesture[] = [
    {
        id: 'spinFaceplant', duration: 3.4, apply: (p, s, {parts, model}) => {
            const stagger = arc(p / 0.24);
            const drop = Math.min(1, Math.max(0, (p - 0.1) / 0.15));
            const up = smooth((p - 0.72) / 0.22);
            const down = drop * drop * (1 - up);
            const lie = smooth((p - 0.25) / 0.08) * (1 - up);
            model.rotation.z += Math.sin(s * 11) * 0.12 * stagger;
            model.rotation.x += 1.45 * down;
            model.position.y += 2 * down;
            parts.rightArm.rotation.x -= 2.95 * down;
            parts.leftArm.rotation.x -= 2.95 * down;
            parts.rightArm.rotation.z -= 0.2 * down;
            parts.leftArm.rotation.z += 0.2 * down;
            parts.head.rotation.x -= 0.15 * lie;
            parts.rightLeg.rotation.x += Math.sin(s * 9) * 0.35 * lie;
            parts.leftLeg.rotation.x -= Math.sin(s * 9) * 0.35 * lie;
        },
        effects: [
            {at: 0.25, run: fx => dust(fx, [fx.point('head', 0, 28, 4), fx.point('body', 0, 18, 3), fx.point('body', 0, 8, 3)], 16, 1.4)},
            {at: 0.3, run: fx => dizzyStars(fx, 1.3)}
        ]
    },
    {
        id: 'spinTopple', duration: 3.4, apply: (p, s, {parts, model}) => {
            const stagger = arc(p / 0.26);
            const drop = Math.min(1, Math.max(0, (p - 0.14) / 0.14));
            const up = smooth((p - 0.7) / 0.24);
            const down = drop * drop * (1 - up);
            const lie = smooth((p - 0.28) / 0.08) * (1 - up);
            model.rotation.y += Math.sin(s * 7) * 0.3 * stagger;
            model.rotation.x += Math.sin(s * 9) * 0.08 * stagger;
            model.rotation.z -= Math.PI / 2 * down;
            model.position.y += 8 * down;
            parts.leftArm.rotation.x -= 1.4 * down;
            parts.rightArm.rotation.z -= 0.6 * lie + Math.sin(s * 8) * 0.3 * lie;
            parts.head.rotation.z -= 0.3 * lie;
            parts.leftLeg.rotation.z += 0.2 * lie;
            parts.rightLeg.rotation.z -= 0.3 * lie;
        },
        effects: [
            {at: 0.28, run: fx => dust(fx, [fx.point('head', 0, 28, 0), fx.point('body', 0, 18, 0), fx.point('leftLeg', 2, 4, 0)], 16, 1.4)},
            {at: 0.32, run: fx => dizzyStars(fx, 1.2)}
        ]
    },
    {
        id: 'spinSitDown', duration: 3.6, apply: (p, s, {parts, model}) => {
            const stagger = arc(p / 0.34);
            const sit = smooth((p - 0.26) / 0.08) * (1 - smooth((p - 0.74) / 0.2));
            const dizzy = arc((p - 0.2) / 0.6);
            model.position.x += Math.sin(s * 5) * 1.6 * stagger;
            model.rotation.z += Math.sin(s * 5 + 1) * 0.14 * stagger;
            model.rotation.y += Math.sin(s * 3) * 0.4 * stagger;
            model.rotation.x -= 0.25 * sit;
            model.position.y -= 5 * sit;
            model.position.z -= 2 * sit;
            parts.rightLeg.rotation.x -= 1.4 * sit;
            parts.leftLeg.rotation.x -= 1.4 * sit;
            parts.rightArm.rotation.z -= 0.7 * stagger * (1 - sit) + 0.5 * sit;
            parts.leftArm.rotation.z += 0.7 * stagger * (1 - sit) + 0.5 * sit;
            parts.head.rotation.z += Math.sin(s * 6) * 0.22 * dizzy;
            parts.head.rotation.x += Math.cos(s * 6) * 0.12 * dizzy;
        },
        effects: [
            {at: 0.3, run: fx => dust(fx, feet(fx), 12, 1.2)},
            {at: 0.2, run: fx => dizzyStars(fx, 2)}
        ]
    }
];

/** The shortest and longest pause between two gestures, in seconds. */
export const GESTURE_PAUSE: [number, number] = [4, 20];

for (const gesture of [...IDLE_GESTURES, ...CLICK_REACTIONS, ...ENTRANCE_GESTURES]) {
    const effects = LATER_EFFECTS[gesture.id];
    if (effects) {
        gesture.effects = [...(gesture.effects ?? []), ...effects];
    }
}
