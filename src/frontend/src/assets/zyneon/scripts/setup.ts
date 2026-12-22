import {reactive, ref} from "vue";
import {useRouter} from "vue-router";
import {startPage} from "./tabs";

/**
 * Where it is kept that the setup was finished or skipped. A new key shows the setup again to everyone who used an
 * older one, on every start until they finish or skip it.
 */
export const SETUP_FINISHED_KEY = "nexapp.neo.setup.done.v2";

/** The keys of older setups, removed once the new one is finished. */
const OLD_SETUP_KEYS = ["nexapp.neo.settings.setup.finished"];

/** The steps of the setup, in their order. */
export const SETUP_STEPS = ["welcome", "theme", "appearance", "account", "import", "start", "done"] as const;

/** A step of the setup. */
export type SetupStep = typeof SETUP_STEPS[number];

/**
 * @returns `true` once the setup was finished or skipped
 */
export function isSetupFinished(): boolean {
    return localStorage.getItem(SETUP_FINISHED_KEY) === "true";
}

/**
 * Marks the setup as finished, the app starts with the start page from now on.
 */
export function finishSetup() {
    localStorage.setItem(SETUP_FINISHED_KEY, "true");
    OLD_SETUP_KEYS.forEach(key => localStorage.removeItem(key));
}

/**
 * @param step a step
 * @returns its number, 0 for the first one
 */
export function stepIndex(step: SetupStep): number {
    return SETUP_STEPS.indexOf(step);
}

/**
 * @param step a step
 * @param direction 1 for the next step, -1 for the one before
 * @returns the step next to it, the step itself at the ends
 */
export function stepNextTo(step: SetupStep, direction: 1 | -1): SetupStep {
    const index = Math.min(SETUP_STEPS.length - 1, Math.max(0, stepIndex(step) + direction));
    return SETUP_STEPS[index]!;
}

/** The page the setup opens when it is finished, chosen on the way (for example the import), `null` for the start page. */
export const setupNextPage = ref<string | null>(null);

/** Where the setup is: the shown step, the steps seen so far and the direction of the last move. */
export const setupState = reactive({
    /** The step that is shown. */
    step: "welcome" as SetupStep,
    /** The steps that were shown already, they can be opened again from the menu. */
    visited: new Set<SetupStep>(["welcome"]),
    /** 1 after going forward, -1 after going back, picks the direction of the animation. */
    direction: 1 as 1 | -1
});

/**
 * Starts the setup at its first step.
 */
export function resetSetup() {
    setupState.step = "welcome";
    setupState.visited = new Set<SetupStep>(["welcome"]);
    setupState.direction = 1;
    setupNextPage.value = null;
}

/**
 * Shows a step of the setup.
 *
 * @param target the step
 */
export function goToStep(target: SetupStep) {
    if (target === setupState.step) return;
    setupState.direction = stepIndex(target) > stepIndex(setupState.step) ? 1 : -1;
    setupState.step = target;
    setupState.visited = new Set(setupState.visited).add(target);
}

/**
 * @returns a function that ends the setup and opens a page: the one given, the one chosen on the way or the start page
 */
export function useSetupFinish(): (page?: string) => void {
    const router = useRouter();
    return (page?: string) => {
        finishSetup();
        const target = page ?? setupNextPage.value ?? startPage();
        setupNextPage.value = null;
        void router.replace(target);
    };
}
