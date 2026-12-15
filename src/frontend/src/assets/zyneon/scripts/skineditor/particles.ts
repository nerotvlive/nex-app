import {BoxGeometry, Group, Mesh, MeshBasicMaterial} from "three";
import type {Vec3} from "./types.ts";

/** How a particle looks and moves. Positions are in model pixels, times in seconds. */
export interface ParticleOptions {
    /** Where the particle starts. */
    position: Vec3;
    /** The start velocity in model pixels per second. */
    velocity?: Vec3;
    /** How fast the particle falls, in model pixels per second squared. */
    gravity?: number;
    /** How much of its velocity the particle loses per second, from 0 to 1. */
    drag?: number;
    /** How long the particle lives. */
    life: number;
    /** The edge length of the cube, or its size per axis. */
    size: number | Vec3;
    /** The colour as `0xRRGGBB`. */
    color: number;
    /** How fast the cube turns, in radians per second. */
    spin?: number;
    /** A fixed rotation of the cube, for parts of small models; without it the cube is turned by chance. */
    rotation?: Vec3;
    /** Shrinks the cube towards the end of its life instead of letting it vanish at once. */
    shrink?: boolean;
    /** A fixed path instead of velocity and gravity: the position at an age. */
    path?: (age: number) => Vec3;
    /** The rotation at an age, for parts of models that are held or worn; replaces {@link rotation} and {@link spin}. */
    orient?: (age: number) => Vec3;
}

/** A living particle. */
interface Particle {
    mesh: Mesh;
    options: ParticleOptions;
    position: Vec3;
    velocity: Vec3;
    age: number;
    size: Vec3;
}

/** The most particles alive at the same time, older ones are dropped first. */
const MAX_PARTICLES = 400;

/**
 * Small coloured cubes for the animations of the player model, in the style of Minecraft particles.
 */
export class ParticleSystem {

    /** The group the particles are drawn in, add it to the scene. */
    readonly group = new Group();
    private readonly geometry = new BoxGeometry(1, 1, 1);
    private readonly materials = new Map<number, MeshBasicMaterial>();
    private particles: Particle[] = [];

    /**
     * @returns `true` while particles are alive
     */
    get active(): boolean {
        return this.particles.length > 0;
    }

    /**
     * Adds a particle.
     */
    spawn(options: ParticleOptions): void {
        if (this.particles.length >= MAX_PARTICLES) {
            this.remove(this.particles.shift()!);
        }
        let material = this.materials.get(options.color);
        if (!material) {
            material = new MeshBasicMaterial({color: options.color});
            this.materials.set(options.color, material);
        }
        const mesh = new Mesh(this.geometry, material);
        const size: Vec3 = typeof options.size === 'number' ? [options.size, options.size, options.size] : options.size;
        mesh.scale.set(size[0], size[1], size[2]);
        if (options.rotation) {
            mesh.rotation.set(options.rotation[0], options.rotation[1], options.rotation[2]);
        } else {
            mesh.rotation.set(Math.random() * Math.PI, Math.random() * Math.PI, 0);
        }
        const position: Vec3 = options.path ? options.path(0) : [...options.position];
        mesh.position.set(position[0], position[1], position[2]);
        this.group.add(mesh);
        this.particles.push({mesh, options, position, velocity: [...(options.velocity ?? [0, 0, 0])], age: 0, size});
    }

    /**
     * Moves all particles and removes the ones whose life is over.
     *
     * @param seconds the time since the last update
     * @returns `true` while particles are alive
     */
    update(seconds: number): boolean {
        const alive: Particle[] = [];
        for (const particle of this.particles) {
            particle.age += seconds;
            const options = particle.options;
            if (particle.age >= options.life) {
                this.remove(particle);
                continue;
            }
            if (options.path) {
                particle.position = options.path(particle.age);
            } else {
                const keep = Math.pow(1 - (options.drag ?? 0), seconds);
                particle.velocity[0] *= keep;
                particle.velocity[1] = particle.velocity[1] * keep - (options.gravity ?? 0) * seconds;
                particle.velocity[2] *= keep;
                for (let axis = 0; axis < 3; axis++) {
                    particle.position[axis] += particle.velocity[axis]! * seconds;
                }
            }
            particle.mesh.position.set(particle.position[0], particle.position[1], particle.position[2]);
            if (options.orient) {
                const rotation = options.orient(particle.age);
                particle.mesh.rotation.set(rotation[0], rotation[1], rotation[2]);
            } else if (options.spin) {
                particle.mesh.rotation.x += options.spin * seconds;
                particle.mesh.rotation.y += options.spin * 0.7 * seconds;
            }
            if (options.shrink !== false) {
                const left = 1 - particle.age / options.life;
                const scale = Math.min(1, left * 3);
                particle.mesh.scale.set(particle.size[0] * scale, particle.size[1] * scale, particle.size[2] * scale);
            }
            alive.push(particle);
        }
        this.particles = alive;
        return alive.length > 0;
    }

    /**
     * Removes all particles.
     */
    clear(): void {
        for (const particle of this.particles) {
            this.remove(particle);
        }
        this.particles = [];
    }

    /**
     * Releases the geometry and the materials.
     */
    dispose(): void {
        this.clear();
        this.geometry.dispose();
        for (const material of this.materials.values()) {
            material.dispose();
        }
        this.materials.clear();
    }

    private remove(particle: Particle): void {
        particle.mesh.removeFromParent();
    }
}
