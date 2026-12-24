import DOMPurify from "dompurify";
import {marked} from "marked";

/**
 * Renders Markdown from instances and resources with `marked` (GitHub flavored: tables, task lists, strikethrough)
 * and cleans the result with `DOMPurify`. HTML in the text is allowed, as in Modrinth descriptions (`<br>`, `<img>`,
 * `<center>`, `<video>`, ...), but scripts, event handlers, styles and forms are removed. Frames are only kept for
 * the video players in {@link EMBED_PREFIXES}, sandboxed. Links, images and videos only keep `http`, `https` and
 * `mailto` addresses.
 */

/** The addresses links and images may point to. */
const SAFE_URL = /^(https?:\/\/|mailto:)/i;

/**
 * The addresses a frame may show: embedded YouTube and Vimeo players. Keep in line with `FRAME_SOURCES` of the
 * Content Security Policy in the backend.
 */
export const EMBED_PREFIXES = [
    "https://www.youtube.com/embed/",
    "https://www.youtube-nocookie.com/embed/",
    "https://player.vimeo.com/video/"
];

/** What an embedded player may do: run its scripts, talk to its own site, go fullscreen and open links in new windows. */
const EMBED_SANDBOX = "allow-scripts allow-same-origin allow-presentation allow-popups";

/** The tags that are always removed, also when the text contains them as HTML. */
const FORBIDDEN_TAGS = ["style", "form", "button", "textarea", "select", "option", "frame", "frameset", "object", "embed", "base", "link", "meta"];

/** The attributes of embedded players that are kept besides the usual ones. */
const EMBED_ATTRIBUTES = ["allow", "allowfullscreen", "frameborder", "referrerpolicy"];

/** The attributes that are always removed. */
const FORBIDDEN_ATTRIBUTES = ["style", "id", "name", "action", "formaction"];

/** The longest text that is rendered, longer texts are cut, so a huge description can't freeze the page. */
export const MAX_MARKDOWN_LENGTH = 300_000;

/** `true` once the hook that checks addresses is added to DOMPurify. */
let hooked = false;

/**
 * @param url an address from a link or an image
 * @returns the address if it is an `http`, `https` or `mailto` address, otherwise `null`
 */
export function safeUrl(url: string): string | null {
    const trimmed = url.trim();
    return SAFE_URL.test(trimmed) ? trimmed : null;
}

/**
 * @param text any text
 * @returns the text with HTML special characters escaped
 */
export function escapeHtml(text: string): string {
    return text
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;")
        .replace(/'/g, "&#39;");
}

/**
 * @param url the address of a frame
 * @returns `true` if it is one of the video players in {@link EMBED_PREFIXES}
 */
export function isEmbed(url: string): boolean {
    const trimmed = url.trim();
    return EMBED_PREFIXES.some(prefix => trimmed.startsWith(prefix));
}

/**
 * Adds the hook that removes unsafe addresses from links, images and videos, keeps only frames of video players
 * (sandboxed) and only disabled checkboxes of task lists, once.
 */
function addHook() {
    if (hooked) {
        return;
    }
    hooked = true;
    DOMPurify.addHook("afterSanitizeAttributes", node => {
        for (const attribute of ["href", "src"]) {
            const value = node.getAttribute(attribute);
            if (value !== null && safeUrl(value) === null) {
                node.removeAttribute(attribute);
            }
        }
        if (node.tagName === "IFRAME") {
            const source = node.getAttribute("src");
            if (source === null || !isEmbed(source)) {
                node.remove();
                return;
            }
            node.setAttribute("sandbox", EMBED_SANDBOX);
            node.setAttribute("loading", "lazy");
            if (!node.getAttribute("referrerpolicy")) {
                node.setAttribute("referrerpolicy", "strict-origin-when-cross-origin");
            }
        }
        if (node.tagName === "VIDEO") {
            node.setAttribute("controls", "");
        }
        if (node.tagName === "INPUT" && node.getAttribute("type") !== "checkbox") {
            node.remove();
        } else if (node.tagName === "INPUT") {
            node.setAttribute("disabled", "");
        }
    });
}

/**
 * Renders Markdown to HTML. Texts longer than {@link MAX_MARKDOWN_LENGTH} are cut. Text that `marked` can't render,
 * for example quotes nested thousands of levels deep, is shown as plain text instead.
 *
 * @param markdown the Markdown text
 * @returns the cleaned HTML, safe to insert with `v-html`; where DOMPurify can't run (without a DOM) the text is only
 * escaped
 */
export function renderMarkdown(markdown: string): string {
    const text = markdown.length > MAX_MARKDOWN_LENGTH ? markdown.slice(0, MAX_MARKDOWN_LENGTH) + "…" : markdown;
    if (!DOMPurify.isSupported) {
        return `<p>${escapeHtml(text)}</p>`;
    }
    addHook();
    let html: string;
    try {
        html = marked.parse(text, {async: false, gfm: true});
    } catch {
        return `<p>${escapeHtml(text)}</p>`;
    }
    return DOMPurify.sanitize(html, {
        ADD_TAGS: ["iframe"],
        ADD_ATTR: EMBED_ATTRIBUTES,
        FORBID_TAGS: FORBIDDEN_TAGS,
        FORBID_ATTR: FORBIDDEN_ATTRIBUTES
    });
}
