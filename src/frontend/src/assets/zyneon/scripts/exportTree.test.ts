import {describe, expect, it} from "vitest";
import {choose, exportSelection, isPartial, toNodes, visibleRows, type ExportNode} from "./exportTree";

/**
 * @returns a game directory with a mods folder (loaded) and a config folder (not loaded)
 */
function tree(): ExportNode[] {
    const nodes = toNodes([
        {name: "mods", folder: true, size: 30, selected: true},
        {name: "config", folder: true, size: 5, selected: true},
        {name: "saves", folder: true, size: 100, selected: false}
    ], "");
    nodes[0]!.children = toNodes([
        {name: "a.jar", folder: false, size: 10, selected: true},
        {name: "b.jar", folder: false, size: 20, selected: true}
    ], "mods");
    return nodes;
}

describe('exportTree', () => {
    it('exports the default folders whole', () => {
        expect(exportSelection(tree(), new Map())).toEqual({paths: ["mods", "config"], size: 35});
    });

    it('exports the chosen parts of a folder', () => {
        const nodes = tree();
        const choices = choose(new Map(), "mods/b.jar", false);
        expect(exportSelection(nodes, choices)).toEqual({paths: ["mods/a.jar", "config"], size: 15});
        expect(isPartial(nodes[0]!, null, choices)).toBe(true);
    });

    it('switching a folder replaces the choices inside it', () => {
        const nodes = tree();
        let choices = choose(new Map(), "mods/b.jar", false);
        choices = choose(choices, "mods", false);
        expect(choices.has("mods/b.jar")).toBe(false);
        choices = choose(choices, "mods/a.jar", true);
        expect(exportSelection(nodes, choices).paths).toEqual(["mods/a.jar", "config"]);
        choices = choose(choices, "saves", true);
        expect(exportSelection(nodes, choices).paths).toEqual(["mods/a.jar", "config", "saves"]);
    });

    it('shows the content of opened folders', () => {
        const rows = visibleRows(tree(), new Set(["mods"]), new Map());
        expect(rows.map(row => row.node.path)).toEqual(["mods", "mods/a.jar", "mods/b.jar", "config", "saves"]);
        expect(rows[1]!.depth).toBe(1);
        expect(rows[1]!.inherited).toBe(true);
    });
});
