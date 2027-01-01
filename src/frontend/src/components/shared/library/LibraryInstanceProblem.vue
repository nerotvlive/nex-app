<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import type {GameProblem} from "../../../assets/zyneon/scripts/gameLogs";

/** A failure the page found itself, for example a refused start or a folder that couldn't be opened. */
export interface LocalProblem {
  /** The key below `pages.library.instance.problems`. */
  kind: "launch" | "folder" | "update" | "action";
  /** The technical reason, `null` if there is none. */
  message: string | null;
}

const props = defineProps<{
  /** What the backend reports, `null` if nothing failed there. */
  problem: GameProblem | null;
  /** What failed in the page, `null` if nothing. */
  local: LocalProblem | null;
  /** `true` while the instance starts or runs, the retry button is hidden then. */
  busy: boolean;
}>();

const emit = defineEmits<{
  /** Start the instance again. */
  retry: [];
  /** Hide the problem. */
  dismiss: [];
  /** Show the output of the game. */
  showLog: [session: string];
  /** Show a file of the game directory, for example the crash report. */
  showFile: [path: string];
}>();

const {t} = useI18n();

/** The shown problem: the one of the page wins, it is newer. */
const kind = computed(() => props.local?.kind ?? props.problem?.kind ?? "launch");

/** The technical reason, if any. */
const detail = computed(() => props.local ? props.local.message : props.problem?.message ?? null);

/** Shows the technical reason. */
const expanded = ref(false);

/** The icon of the problem. */
const icon = computed(() => {
  switch (kind.value) {
    case "crash":
      return "icon-heart-crack";
    case "prepare":
    case "install":
      return "icon-cloud-off";
    case "folder":
      return "icon-folder-x";
    case "update":
      return "icon-circle-arrow-up";
    default:
      return "icon-octagon-alert";
  }
});

/** The text below the title, with the exit code of a crash. */
const description = computed(() => {
  if (kind.value === "crash" && props.problem?.exitCode !== null && props.problem?.exitCode !== undefined) {
    return t("pages.library.instance.problems.crash.textCode", {code: props.problem.exitCode});
  }
  return t("pages.library.instance.problems." + kind.value + ".text");
});

/** `true` if starting again can help. */
const canRetry = computed(() => !props.busy && kind.value !== "folder" && kind.value !== "update");
</script>

<template>
  <Card border-override="1px solid var(--zyn-border)" background-override="var(--zyn-background)" class="problem" role="alert">
    <div class="flex flex-col gap-2 p-4 relative">
      <div class="flex gap-4 items-center">
        <i class="flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-danger-trans shrink-0" :class="icon"></i>
        <span class="flex flex-col grow min-w-0"><span class="font-bold">{{ t("pages.library.instance.problems." + kind + ".title") }}</span><span class="text-sm opacity-50">{{ description }}</span></span>
        <div class="">
          <button type="button" class="zyn-btn absolute compact transparent shrink-0 top-2 right-2" v-tooltip="t('pages.library.instance.problems.dismiss')" :aria-label="t('pages.library.instance.problems.dismiss')" @click="emit('dismiss')"><i class="icon-x"></i></button>
        </div>
      </div>
      <pre v-if="detail && expanded" class="problem-detail zyn-ov-darker-200 zyn-br-md">{{ detail }}</pre>
      <div class="flex flex-wrap gap-2 justify-end">
        <button v-if="detail" type="button" class="zyn-btn compact transparent" @click="expanded = !expanded"><i :class="expanded ? 'icon-chevron-up' : 'icon-info'"></i>{{ expanded ? t("pages.library.instance.problems.hideDetails") : t("pages.library.instance.problems.details") }}</button>
        <button v-if="!local && problem?.crashReport" type="button" class="zyn-btn compact darker" @click="emit('showFile', problem.crashReport)"><i class="icon-bug"></i>{{ t("pages.library.instance.problems.crashReport") }}</button>
        <button v-if="!local && problem?.session" type="button" class="zyn-btn compact darker" @click="emit('showLog', problem.session)"><i class="icon-terminal"></i>{{ t("pages.library.instance.problems.showLog") }}</button>
        <button v-if="canRetry" type="button" class="zyn-btn compact accent" @click="emit('retry')"><i class="icon-rotate-cw"></i>{{ t("pages.library.instance.problems.retry") }}</button>
      </div>
    </div>
  </Card>
</template>

<style scoped>
.problem {
  position: absolute;
  right: 1rem;
  bottom: 1rem;
  z-index: 15;
  width: min(26rem, calc(100% - 2rem));
  box-shadow: 0 0.75rem 2rem rgb(0 0 0 / 0.35);
  animation: problem-in 0.2s ease-out;
}

@keyframes problem-in {
  from {
    opacity: 0;
    transform: translateY(0.75rem);
  }
}

:root.zyn-animations-none .problem {
  animation: none;
}

.problem-detail {
  margin: 0;
  padding: 0.5rem 0.75rem;
  max-height: 8rem;
  overflow: auto;
  font-size: 0.75rem;
  white-space: pre-wrap;
  word-break: break-word;
  user-select: text;
}
</style>
