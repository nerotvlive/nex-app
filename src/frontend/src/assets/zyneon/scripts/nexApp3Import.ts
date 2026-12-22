import {onMounted, onUnmounted, ref} from "vue";
import {hasBackend, ipcInvoke} from "./api";
import {refreshInstances} from "./instances";

/** An instance of the NEX App 3 that was taken over and whose old folder may be deleted. */
export interface NexApp3Import {
    /** The game directory in the NEX App 3. */
    folder: string;
    /** The id of the new instance. */
    instance: string;
    /** The name of the instance. */
    name: string;
}

/** What the backend reports about taking over the NEX App 3. */
interface NexApp3Status {
    /** `true` while instances are copied. */
    running: boolean;
    /** The imports whose old folders the user wasn't asked about yet. */
    pending: NexApp3Import[];
}

/** How often the status is asked while instances are copied, in milliseconds. */
const POLL = 2000;

/**
 * Follows the automatic import of the NEX App 3 while the component is mounted: reloads the instances when new ones
 * came in and offers the imports whose old folders the user can delete.
 *
 * @returns the imports to ask about, and `answer` to keep (`false`) or delete (`true`) their old folders
 */
export function useNexApp3Import() {
    const pending = ref<NexApp3Import[]>([]);
    const busy = ref(false);
    let timer: ReturnType<typeof setTimeout> | undefined;
    let known = 0;
    let stopped = false;

    /** Asks the backend and polls again while instances are copied. */
    async function check() {
        if (!hasBackend() || stopped) return;
        try {
            const status = await ipcInvoke<NexApp3Status>("imports.nexApp3");
            if (status.pending.length !== known) {
                known = status.pending.length;
                await refreshInstances();
            }
            pending.value = status.running ? [] : status.pending;
            if (status.running) timer = setTimeout(check, POLL);
        } catch {
            pending.value = [];
        }
    }

    /**
     * Answers the question about the old folders.
     *
     * @param remove `true` to delete the old folders, `false` to keep them
     */
    async function answer(remove: boolean) {
        busy.value = true;
        try {
            await ipcInvoke("imports.nexApp3Cleanup", {delete: remove});
        } catch {
            // The question comes again on the next start.
        } finally {
            busy.value = false;
            pending.value = [];
            known = 0;
        }
    }

    onMounted(check);
    onUnmounted(() => {
        stopped = true;
        clearTimeout(timer);
    });
    return {pending, busy, answer};
}
