import {describe, expect, it, vi} from "vitest";

vi.mock("./lang", () => ({
    i18n: {global: {t: (key: string) => "t:" + key}}
}));

import {ContextMenu, isSelectable, resolveEntries, type ContextMenuContext, type ContextMenuEntry} from "./contextMenu";

function element(): HTMLElement {
    return {} as unknown as HTMLElement;
}

function contextFor(...path: HTMLElement[]): ContextMenuContext {
    return {event: {} as MouseEvent, target: path[0], path};
}

describe("resolveEntries", () => {
    const context = contextFor(element());

    it("drops hidden entries and decides dynamic values when the menu opens", () => {
        const entries: ContextMenuEntry[] = [
            {id: "shown", label: "Shown"},
            {id: "hidden", label: "Hidden", visible: false},
            {id: "later", label: "Later", visible: () => true, disabled: () => true}
        ];
        const resolved = resolveEntries(entries, context);
        expect(resolved).toHaveLength(2);
        expect(resolved[1]).toMatchObject({id: "later", disabled: true});
    });

    it("translates label keys and prefers a given label", () => {
        const resolved = resolveEntries([{labelKey: "a.b"}, {label: "Plain", labelKey: "a.c"}], context);
        expect(resolved[0]).toMatchObject({label: "t:a.b"});
        expect(resolved[1]).toMatchObject({label: "Plain"});
    });

    it("cleans up separators at the ends and in a row", () => {
        const resolved = resolveEntries([
            {separator: true}, {label: "A"}, {separator: true}, {label: "Hidden", visible: false}, {separator: true}, {label: "B"}, {separator: true}
        ], context);
        expect(resolved.map(entry => "separator" in entry ? "-" : "label" in entry ? entry.label : "")).toEqual(["A", "-", "B"]);
    });

    it("drops submenus without visible entries", () => {
        const resolved = resolveEntries([{label: "Parent", children: [{label: "Child", visible: false}]}], context);
        expect(resolved).toHaveLength(0);
    });

    it("does not select disabled entries, headings or separators", () => {
        const resolved = resolveEntries([{headingKey: "h"}, {separator: true}, {label: "A", disabled: true}, {label: "B"}], context);
        expect(resolved.filter(isSelectable)).toHaveLength(1);
    });
});

describe("ContextMenu.collect", () => {
    it("lists the entries of the innermost element first, then the app", () => {
        const outer = element();
        const inner = element();
        const removeOuter = ContextMenu.attach(outer, () => [{id: "outer", label: "Outer"}]);
        const removeInner = ContextMenu.attach(inner, () => [{id: "inner", label: "Inner"}]);
        const removeApp = ContextMenu.register(() => [{id: "app", label: "App"}]);
        const resolved = ContextMenu.collect(contextFor(inner, outer));
        const ids = resolved.map(entry => "separator" in entry ? "-" : "id" in entry ? entry.id : "");
        expect(ids).toEqual(["inner", "-", "outer", "-", "app"]);
        removeOuter();
        removeInner();
        removeApp();
    });

    it("stops listing entries once a provider is removed", () => {
        const target = element();
        const remove = ContextMenu.attach(target, () => [{id: "x", label: "X"}]);
        remove();
        expect(ContextMenu.collect(contextFor(target))).toHaveLength(0);
    });
});

describe("ContextMenu.choose", () => {
    it("runs the action and closes the menu unless the entry keeps it open", () => {
        const action = vi.fn();
        ContextMenu.openAt(10, 10, [{id: "go", label: "Go", action}, {id: "stay", label: "Stay", keepOpen: true, action}], contextFor(element()));
        expect(ContextMenu.state.open).toBe(true);
        const [go, stay] = ContextMenu.state.entries.filter(isSelectable);
        ContextMenu.choose(stay);
        expect(ContextMenu.state.open).toBe(true);
        ContextMenu.choose(go);
        expect(ContextMenu.state.open).toBe(false);
        expect(action).toHaveBeenCalledTimes(2);
    });

    it("runs an entry with a submenu only if it has an action of its own", () => {
        const action = vi.fn();
        const child = {label: "Child", action: vi.fn()};
        ContextMenu.openAt(10, 10, [{id: "plain", label: "Plain", children: [child]}, {id: "both", label: "Both", action, children: [child]}], contextFor(element()));
        const [plain, both] = ContextMenu.state.entries.filter(isSelectable);
        ContextMenu.choose(plain);
        expect(ContextMenu.state.open).toBe(true);
        ContextMenu.choose(both);
        expect(ContextMenu.state.open).toBe(false);
        expect(action).toHaveBeenCalledTimes(1);
    });
});
