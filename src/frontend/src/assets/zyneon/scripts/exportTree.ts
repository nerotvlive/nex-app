import type {PackExportEntry} from "./packs";

/** A file or folder in the export dialog. */
export interface ExportNode {
    /** The name. */
    name: string;
    /** The path in the game directory, with `/`. */
    path: string;
    /** `true` for a folder. */
    folder: boolean;
    /** The size in bytes, of all files for a folder. */
    size: number;
    /** `true` if it is exported unless the user changes it, only used in the game directory. */
    selected: boolean;
    /** The files and folders inside, `null` until the folder was opened once. */
    children: ExportNode[] | null;
}

/** A row of the export dialog: a node and how deep it is. */
export interface ExportRow {
    /** The file or folder. */
    node: ExportNode;
    /** 0 in the game directory, one more for each folder above it. */
    depth: number;
    /** Whether the folder above it is exported, `null` in the game directory. */
    inherited: boolean | null;
}

/**
 * @param entries the entries of a folder as the backend lists them
 * @param parent  the path of the folder, empty for the game directory
 * @returns the entries as nodes
 */
export function toNodes(entries: PackExportEntry[], parent: string): ExportNode[] {
    return entries.map(entry => ({
        name: entry.name,
        path: parent ? parent + "/" + entry.name : entry.name,
        folder: entry.folder,
        size: entry.size,
        selected: entry.selected,
        children: null
    }));
}

/**
 * @param nodes   the nodes of the game directory
 * @param open    the paths of the opened folders
 * @param choices what the user switched, by path
 * @returns the rows to show, the content of opened folders below them
 */
export function visibleRows(nodes: ExportNode[], open: Set<string>, choices: Map<string, boolean>): ExportRow[] {
    const rows: ExportRow[] = [];
    const add = (list: ExportNode[], depth: number, inherited: boolean | null) => {
        for (const node of list) {
            rows.push({node, depth, inherited});
            if (node.folder && open.has(node.path) && node.children) add(node.children, depth + 1, isChosen(node, inherited, choices));
        }
    };
    add(nodes, 0, null);
    return rows;
}

/**
 * @param path    a path
 * @param choices what the user switched on (`true`) or off (`false`), by path
 * @returns `true` if a file or folder inside the path was switched
 */
export function hasChoicesInside(path: string, choices: Map<string, boolean>): boolean {
    const prefix = path + "/";
    for (const key of choices.keys()) {
        if (key.startsWith(prefix)) return true;
    }
    return false;
}

/**
 * @param node     a node
 * @param inherited whether the folder above it is exported, `null` in the game directory
 * @param choices  what the user switched, by path
 * @returns `true` if the node is exported
 */
export function isChosen(node: ExportNode, inherited: boolean | null, choices: Map<string, boolean>): boolean {
    const choice = choices.get(node.path);
    if (choice !== undefined) return choice;
    return inherited ?? node.selected;
}

/**
 * Switches a file or folder on or off, with everything inside it.
 *
 * @param choices what the user switched, by path
 * @param path    the file or folder
 * @param chosen  `true` to export it
 * @returns the new choices
 */
export function choose(choices: Map<string, boolean>, path: string, chosen: boolean): Map<string, boolean> {
    const next = new Map(choices);
    const prefix = path + "/";
    for (const key of [...next.keys()]) {
        if (key.startsWith(prefix)) next.delete(key);
    }
    next.set(path, chosen);
    return next;
}

/**
 * Works out what to export: whole folders where nothing inside was switched, otherwise the chosen parts of them.
 *
 * @param nodes   the nodes of the game directory
 * @param choices what the user switched, by path
 * @returns the paths to export and their size in bytes
 */
export function exportSelection(nodes: ExportNode[], choices: Map<string, boolean>): {paths: string[], size: number} {
    const paths: string[] = [];
    let size = 0;
    const walk = (list: ExportNode[], inherited: boolean | null) => {
        for (const node of list) {
            const chosen = isChosen(node, inherited, choices);
            if (node.folder && node.children && hasChoicesInside(node.path, choices)) {
                walk(node.children, chosen);
            } else if (chosen) {
                paths.push(node.path);
                size += node.size;
            }
        }
    };
    walk(nodes, null);
    return {paths, size};
}

/**
 * @param node    a folder
 * @param inherited whether the folder above it is exported, `null` in the game directory
 * @param choices what the user switched, by path
 * @returns `true` if only some of the files inside the folder are exported
 */
export function isPartial(node: ExportNode, inherited: boolean | null, choices: Map<string, boolean>): boolean {
    if (!node.folder || !node.children || !hasChoicesInside(node.path, choices)) return false;
    const chosen = isChosen(node, inherited, choices);
    return node.children.some(child => isChosen(child, chosen, choices) !== chosen || isPartial(child, chosen, choices));
}
