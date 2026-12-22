<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {launchInstance, refreshInstances, stopInstance, useInstanceStates, type LocalInstance} from "../../../assets/zyneon/scripts/instances";
import {offeredUpgrade, packInfo, updatePack} from "../../../assets/zyneon/scripts/packs";

const props = defineProps<{
  /** The instance the button starts. */
  instance: LocalInstance;
}>();

const emit = defineEmits<{
  /** The player has to sign in first. */
  loginRequired: [];
  /** The start needs the instance view, for example to ask about a modpack update, or failed. */
  open: [];
}>();

const {t} = useI18n();
const {states, games, refresh} = useInstanceStates();

/** What the instance does: `PREPARING`, `RUNNING`, `FAILED` or nothing. */
const state = computed(() => states.value[props.instance.id]);

/** `true` while this button starts, updates or stops. */
const working = ref(false);

/** `true` while the modpack is updated before the start. */
const updating = ref(false);

/** How many games of the instance run. */
const running = computed(() => games.value[props.instance.id]?.length ?? 0);

/** The text of the button, like the big play button of the instance view. */
const label = computed(() => {
  if (state.value === "RUNNING") return running.value > 1 ? t("pages.library.instance.stopAll") : t("pages.library.instance.running");
  if (updating.value || state.value === "UPDATING") return t("pages.library.instance.updatingPack");
  if (state.value === "PREPARING" || working.value) return t("pages.library.instance.preparing");
  return t("pages.library.instance.play");
});

/** The icon of the button. */
const icon = computed(() => {
  if (state.value === "RUNNING") return "bi-stop-fill";
  if (state.value === "UPDATING") return "bi-arrow-repeat";
  if (state.value === "PREPARING" || working.value) return "bi-hourglass-split";
  return "bi-play-fill";
});

/**
 * Starts the instance; a modpack update is installed first, or left to the instance view if it has to ask, also about
 * a newer Minecraft version of the pack.
 */
async function start() {
  const instance = props.instance;
  if (instance.autoUpdate !== false) {
    const link = await packInfo(instance.id).catch(() => null);
    if (offeredUpgrade(instance.id, link) || (link?.update && link.updateMode === "ask")) {
      emit("open");
      return;
    }
    if (link?.update && link.updateMode !== "background") {
      updating.value = true;
      try {
        await updatePack(instance.id);
        await refreshInstances();
      } catch {
        updating.value = false;
      }
      updating.value = false;
    }
  }
  await launchInstance(instance.id);
}

/** Starts or stops the instance. */
async function click() {
  if (working.value || state.value === "PREPARING" || state.value === "UPDATING") return;
  working.value = true;
  try {
    if (state.value === "RUNNING") {
      await stopInstance(props.instance.id);
    } else {
      await start();
    }
  } catch (reason) {
    if (reason instanceof IpcError && reason.status === 401) {
      emit("loginRequired");
    } else if (!(reason instanceof IpcError && reason.status === 409)) {
      emit("open");
    }
  } finally {
    working.value = false;
    await refresh();
  }
}
</script>

<template>
  <button type="button" class="play-button" :class="{running: state === 'RUNNING', busy: state === 'PREPARING' || state === 'UPDATING' || working}" :disabled="state === 'PREPARING' || state === 'UPDATING' || working" @click.stop="click"><i class="bi" :class="icon"/>{{ label }}</button>
</template>

<style scoped>
.play-button {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  height: 1.5rem;
  padding: 0 0.6rem;
  border: none;
  border-radius: calc(0.625 * var(--zyn-br, 1rem));
  background: var(--zyn-accent);
  color: #ffffff;
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.play-button:hover:not(:disabled) {
  background: var(--zyn-accent-alt);
}

.play-button.running {
  background: var(--zyn-danger);
}

.play-button.running:hover:not(:disabled) {
  background: var(--zyn-danger-alt);
}

.play-button.busy {
  background: var(--zyn-warning);
  cursor: progress;
}
</style>
