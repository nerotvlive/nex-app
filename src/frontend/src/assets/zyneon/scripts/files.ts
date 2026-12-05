declare global {
    interface Window {
        textFileOpen?: (requestId: string, title: string, filterName: string, extension: string) => Promise<unknown>;
        textFileSave?: (requestId: string, title: string, filterName: string, extension: string, fileName: string, text: string) => Promise<unknown>;
        nexTextFileResolve?: (requestId: string, result: TextFileResult) => void;
    }
}

interface TextFileResult {
    status: "ok" | "cancelled" | "unavailable" | "error";
    name?: string;
    text?: string;
    message?: string;
}

/** What a text file dialog shows and accepts. */
export interface TextFileOptions {
    /** The title of the dialog. */
    title: string;
    /** The name of the file type in the dialog, for example `NEX App theme`. */
    filterName: string;
    /** The extension without dot, for example `json`. */
    extension: string;
}

/** An opened text file. */
export interface TextFile {
    name: string;
    text: string;
}

const MAX_FILE_SIZE = 1024 * 1024;
const pending = new Map<string, (result: TextFileResult) => void>();
const nativeWindow = typeof window.pageLoadEvent === "function";

window.nexTextFileResolve = (requestId: string, result: TextFileResult) => {
    const resolve = pending.get(requestId);
    if (resolve) {
        pending.delete(requestId);
        resolve(result);
    }
};

function request(call: (requestId: string) => Promise<unknown> | undefined): Promise<TextFileResult> {
    const requestId = "text-" + Date.now().toString(36) + "-" + Math.random().toString(36).substring(2, 8);
    return new Promise<TextFileResult>((resolve, reject) => {
        pending.set(requestId, resolve);
        try {
            call(requestId)?.catch(error => {
                pending.delete(requestId);
                reject(error);
            });
        } catch (error) {
            pending.delete(requestId);
            reject(error);
        }
    });
}

/** @returns `true` if the file dialogs of the app are used, in the web version the browser picker and downloads are used */
export function hasNativeTextFiles(): boolean {
    return nativeWindow && typeof window.textFileOpen === "function" && typeof window.textFileSave === "function";
}

function pickInBrowser(options: TextFileOptions): Promise<TextFile | null> {
    return new Promise((resolve, reject) => {
        const input = document.createElement("input");
        input.type = "file";
        input.accept = "." + options.extension;
        input.addEventListener("cancel", () => resolve(null));
        input.addEventListener("change", async () => {
            const file = input.files?.[0];
            if (!file) {
                resolve(null);
            } else if (file.size > MAX_FILE_SIZE) {
                reject(new Error("The file is too large"));
            } else {
                resolve({name: file.name, text: await file.text()});
            }
        });
        input.click();
    });
}

function downloadInBrowser(fileName: string, text: string) {
    const url = URL.createObjectURL(new Blob([text], {type: "application/json"}));
    const link = document.createElement("a");
    link.href = url;
    link.download = fileName;
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

/**
 * Lets the user pick a text file: with the file dialog of the app, or the browser picker in the web version and where the
 * app can't show a dialog.
 *
 * @returns the file, `null` if the user cancelled
 * @throws Error if the file can't be read or is larger than 1 MB
 */
export async function openTextFile(options: TextFileOptions): Promise<TextFile | null> {
    if (hasNativeTextFiles()) {
        const result = await request(id => window.textFileOpen!(id, options.title, options.filterName, options.extension));
        if (result.status === "ok") return {name: result.name ?? "", text: result.text ?? ""};
        if (result.status === "cancelled") return null;
        if (result.status === "error") throw new Error(result.message ?? "The file could not be read");
    }
    return pickInBrowser(options);
}

/**
 * Saves a text file: with the save dialog of the app, or as a download in the web version and where the app can't show a
 * dialog.
 *
 * @param fileName the suggested file name with extension
 * @returns `false` if the user cancelled the dialog
 * @throws Error if the file can't be written
 */
export async function saveTextFile(options: TextFileOptions, fileName: string, text: string): Promise<boolean> {
    if (hasNativeTextFiles()) {
        const result = await request(id => window.textFileSave!(id, options.title, options.filterName, options.extension, fileName, text));
        if (result.status === "ok") return true;
        if (result.status === "cancelled") return false;
        if (result.status === "error") throw new Error(result.message ?? "The file could not be saved");
    }
    downloadInBrowser(fileName, text);
    return true;
}
