import {describe, expect, it} from "vitest";
import {escapeHtml, isEmbed, MAX_MARKDOWN_LENGTH, renderMarkdown, safeUrl} from "./markdown";

describe("markdown", () => {
    it("keeps only http, https and mailto addresses", () => {
        expect(safeUrl(" https://example.com ")).toBe("https://example.com");
        expect(safeUrl("mailto:me@example.com")).toBe("mailto:me@example.com");
        expect(safeUrl("javascript:alert(1)")).toBeNull();
        expect(safeUrl("file:///etc/passwd")).toBeNull();
        expect(safeUrl("data:image/png;base64,AAAA")).toBeNull();
    });

    it("only embeds YouTube and Vimeo players", () => {
        expect(isEmbed("https://www.youtube.com/embed/abc")).toBe(true);
        expect(isEmbed("https://www.youtube-nocookie.com/embed/abc")).toBe(true);
        expect(isEmbed("https://player.vimeo.com/video/123")).toBe(true);
        expect(isEmbed("https://www.youtube.com/watch?v=abc")).toBe(false);
        expect(isEmbed("https://evil.example/embed/")).toBe(false);
        expect(isEmbed("https://www.youtube.com.evil.example/embed/")).toBe(false);
    });

    it("cuts huge texts and never throws for deeply nested quotes", () => {
        const huge = renderMarkdown("a".repeat(MAX_MARKDOWN_LENGTH * 2));
        expect(huge.length).toBeLessThan(MAX_MARKDOWN_LENGTH + 20);
        expect(() => renderMarkdown(">".repeat(200_000))).not.toThrow();
    });

    it("escapes HTML special characters", () => {
        expect(escapeHtml("<a href=\"x\">'&'</a>")).toBe("&lt;a href=&quot;x&quot;&gt;&#39;&amp;&#39;&lt;/a&gt;");
    });

    it("only escapes the text where DOMPurify can't run", () => {
        expect(renderMarkdown("<script>alert(1)</script>")).toBe("<p>&lt;script&gt;alert(1)&lt;/script&gt;</p>");
    });
});
