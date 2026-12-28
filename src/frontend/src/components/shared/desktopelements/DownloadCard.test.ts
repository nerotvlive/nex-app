import {createSSRApp, h} from "vue";
import {renderToString} from "vue/server-renderer";
import {createI18n} from "vue-i18n";
import {describe, expect, it, vi} from "vitest";
import DownloadCard from "./DownloadCard.vue";
import de from "../../../assets/zyneon/locales/de.json";
import en from "../../../assets/zyneon/locales/en.json";
import fr from "../../../assets/zyneon/locales/fr.json";

vi.hoisted(() => {
    // The download store registers a callback for the backend on `window`, the tests run without a DOM
    (globalThis as {window?: unknown}).window ??= globalThis;
});

const messages = {de, en, fr};
const job = {id: "test", kind: "java" as const, version: "21", received: 0, downloaded: 0, size: -1, done: 0, total: 0, paused: false};

describe("download recovery controls", () => {
    it.each(["de", "en", "fr"] as const)("shows the failure, retry and cancel in %s", async locale => {
        const app = createSSRApp(() => h(DownloadCard, {job: {...job, httpStatus: 429}, failed: true}));
        app.use(createI18n({legacy: false, locale, messages}));
        app.directive("tooltip", {});
        const html = await renderToString(app);
        const {actions, states} = messages[locale].pages.downloads;
        expect(html).toContain(states.httpError.replace("{code}", "429"));
        expect(html).toContain(actions.retry);
        expect(html).toContain(actions.cancel);
        expect(html).not.toContain(actions.pause);
    });
});
