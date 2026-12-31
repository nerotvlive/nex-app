import {beforeAll, describe, expect, it, vi} from "vitest";
import type {DownloadEntry} from "./downloads";

/** The module under test, loaded after the browser window is stubbed, it registers a callback on it. */
let downloads: typeof import("./downloads");

beforeAll(async () => {
    vi.stubGlobal("window", {});
    downloads = await import("./downloads");
});

const remainingSeconds = (entry: DownloadEntry) => downloads.remainingSeconds(entry);
const formatDuration = (seconds: number) => downloads.formatDuration(seconds);

/**
 * @param values the fields that differ from an empty download
 * @returns a download group for the tests
 */
const job = (values: Partial<DownloadEntry>): DownloadEntry => ({
    id: "a", kind: "java", version: "25", paused: false, received: 0, downloaded: 0, size: -1, done: 0, total: 0, ...values
});

describe("remainingSeconds", () => {
    it("divides the missing bytes by the average speed so far", () => {
        expect(remainingSeconds(job({size: 1000, downloaded: 250, elapsedMillis: 10_000}))).toBe(30);
    });

    it("uses the progress of the work units for Minecraft", () => {
        expect(remainingSeconds(job({kind: "minecraft", done: 25, total: 100, size: 5000, elapsedMillis: 20_000}))).toBe(60);
    });

    it("gives no estimate while paused, just started or without a size", () => {
        expect(remainingSeconds(job({size: 1000, downloaded: 250, elapsedMillis: 10_000, paused: true}))).toBeUndefined();
        expect(remainingSeconds(job({size: 1000, downloaded: 250, elapsedMillis: 1_000}))).toBeUndefined();
        expect(remainingSeconds(job({downloaded: 250, elapsedMillis: 10_000}))).toBeUndefined();
    });
});

describe("formatDuration", () => {
    it("writes minutes and seconds, and hours only when needed", () => {
        expect(formatDuration(65)).toBe("1:05");
        expect(formatDuration(3725)).toBe("1:02:05");
    });
});
