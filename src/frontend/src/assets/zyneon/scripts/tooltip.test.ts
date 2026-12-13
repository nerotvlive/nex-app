import {describe, expect, it} from "vitest";
import {Tooltip} from "./tooltip";

interface FakeElement {
    nodeType: number;
    tagName: string;
    textContent: string;
    parentElement: FakeElement | null;
    attributes: Record<string, string>;
    hasAttribute(name: string): boolean;
    setAttribute(name: string, value: string): void;
    removeAttribute(name: string): void;
}

function fake(tagName: string, parent: FakeElement | null = null, textContent = ""): FakeElement {
    const attributes: Record<string, string> = {};
    return {
        nodeType: 1,
        tagName,
        textContent,
        parentElement: parent,
        attributes,
        hasAttribute: (name: string): boolean => name in attributes,
        setAttribute: (name: string, value: string): void => {
            attributes[name] = value;
        },
        removeAttribute: (name: string): void => {
            delete attributes[name];
        }
    };
}

describe("Tooltip", () => {
    it("finds the nearest ancestor with a tooltip", () => {
        const outer = fake("DIV");
        const inner = fake("SPAN", outer);
        Tooltip.register(outer as unknown as Element, "Outer");
        expect(Tooltip.resolve(inner as unknown as EventTarget)).toBe(outer);
        Tooltip.register(inner as unknown as Element, "Inner");
        expect(Tooltip.resolve(inner as unknown as EventTarget)).toBe(inner);
    });

    it("finds nothing once the tooltip is removed", () => {
        const element = fake("DIV");
        Tooltip.register(element as unknown as Element, "Text");
        Tooltip.register(element as unknown as Element, "");
        expect(Tooltip.resolve(element as unknown as EventTarget)).toBeNull();
    });

    it("gives buttons without text an aria-label", () => {
        const button = fake("BUTTON");
        Tooltip.register(button as unknown as Element, "Close");
        expect(button.attributes["aria-label"]).toBe("Close");
        Tooltip.register(button as unknown as Element, "Shut");
        expect(button.attributes["aria-label"]).toBe("Shut");
        Tooltip.unregister(button as unknown as Element);
        expect(Tooltip.resolve(button as unknown as EventTarget)).toBeNull();
    });

    it("keeps an own aria-label and the label of buttons with text", () => {
        const own = fake("BUTTON");
        own.setAttribute("aria-label", "Own");
        Tooltip.register(own as unknown as Element, "Tip");
        expect(own.attributes["aria-label"]).toBe("Own");
        const withText = fake("BUTTON", null, "Save");
        Tooltip.register(withText as unknown as Element, "Tip");
        expect(withText.hasAttribute("aria-label")).toBe(false);
    });

    it("resolves the parent of a text node", () => {
        const element = fake("P");
        const text = {nodeType: 3, parentElement: element};
        Tooltip.register(element as unknown as Element, "Text");
        expect(Tooltip.resolve(text as unknown as EventTarget)).toBe(element);
    });
});
