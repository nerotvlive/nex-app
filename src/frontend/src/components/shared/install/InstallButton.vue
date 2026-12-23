<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import PackInstallDialog from "./PackInstallDialog.vue";
import ContentInstallDialog from "./ContentInstallDialog.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {contentKindOf, installContent, runningInstalls, type ContentFileKind, type ContentSource} from "../../../assets/zyneon/scripts/content";
import type {ProjectKind, SourceId} from "../../../assets/zyneon/scripts/search";
import {useInstances} from "../../../assets/zyneon/scripts/instances";

defineOptions({inheritAttrs: false});

const props = withDefaults(defineProps<{
  /** The kind of the project. */
  kind: ProjectKind;
  /** The platform to install from. */
  source: SourceId;
  /** The project. */
  projectId: string;
  /** The name of the project. */
  title: string;
  /** The icon of the project, `null` without one. */
  iconUrl?: string | null;
  /** The instance to install into, `null` to ask for one. */
  instance?: string | null;
  /** `true` if the project is in the instance already. */
  installed?: boolean;
  /** The version to install, `null` for the newest that fits. */
  versionId?: string | null;
  /** `true` to show only the icon. */
  iconOnly?: boolean;
}>(), {iconUrl: null, instance: null, installed: false, versionId: null, iconOnly: false});

const emit = defineEmits<{
  /** The project was installed into an instance. */
  installed: [instanceId: string];
}>();

const {t} = useI18n();
const {instances} = useInstances();

/** The dialog that is open. */
const dialog = ref<"pack" | "content" | null>(null);
/** `true` while the project is installed into the target instance. */
const running = ref(false);
/** The error of the last install, empty without one. */
const error = ref("");

/** @returns the folder kind of the project, `null` for modpacks and worlds */
const contentKind = computed<ContentFileKind | null>(() => contentKindOf(props.kind));

/** @returns the platform for single files, `null` for Zyndex indexes, which only have modpacks */
const contentSource = computed<ContentSource | null>(() => props.source === "modrinth" || props.source === "curseforge" ? props.source : null);

/** @returns `true` if mods go into a target instance that isn't changeable */
const targetLocked = computed<boolean>(() => props.kind === "mod" && !!props.instance && instances.value.find((entry) => entry.id === props.instance)?.editable === false);

/** @returns `true` while this project is installed anywhere in the app: here, through a dialog or from another page */
const busy = computed<boolean>(() => {
  if (running.value) {
    return true;
  }
  if (props.kind === "modpack") {
    return runningInstalls.value.has(`pack:${props.source}:${props.projectId}`);
  }
  if (props.instance) {
    return runningInstalls.value.has(`${props.instance}:${props.source}:${props.projectId}`);
  }
  const suffix: string = `:${props.source}:${props.projectId}`;
  return [...runningInstalls.value].some((key: string) => !key.startsWith("pack:") && key.endsWith(suffix));
});
/** @returns `true` if the button can install something; an installed project can be installed again */
const usable = computed<boolean>(() => !busy.value && !targetLocked.value && (props.kind === "modpack" || (contentKind.value !== null && contentSource.value !== null)));

/** @returns the tooltip of the button */
const tooltip = computed<string | null>(() => {
  if (error.value) {
    return error.value;
  }
  if (targetLocked.value) {
    return t("install.lockedHere");
  }
  if (props.kind === "world") {
    return t("pages.search.results.installSoon");
  }
  if (busy.value) {
    return props.iconOnly ? t("install.running") : null;
  }
  if (props.installed) {
    return props.versionId ? t("install.reinstallVersionHint") : t("install.reinstallHint");
  }
  return props.iconOnly ? t("install.install") : null;
});

/** Installs the project, directly if the target is known, otherwise through a dialog. */
const install = async (): Promise<void> => {
  error.value = "";
  if (props.kind === "modpack") {
    dialog.value = "pack";
    return;
  }
  const kind: ContentFileKind | null = contentKind.value;
  const source: ContentSource | null = contentSource.value;
  if (!kind || !source) {
    return;
  }
  if (!props.instance) {
    dialog.value = "content";
    return;
  }
  running.value = true;
  try {
    await installContent(props.instance, kind, source, props.projectId, props.versionId, props.installed);
    emit("installed", props.instance);
  } catch (reason) {
    error.value = reason instanceof IpcError && reason.status === 409 ? t("install.noFittingVersionHere")
        : reason instanceof IpcError && reason.status === 403 ? t("install.lockedHere") : t("install.failed");
  } finally {
    running.value = false;
  }
};

/** @returns the text of the button */
const label = computed<string>(() => {
  if (busy.value) {
    return t("install.running");
  }
  return props.installed ? t("install.reinstall") : t("install.install");
});
/** @returns the icon of the button */
const icon = computed<string>(() => {
  if (busy.value) {
    return "bi-arrow-repeat install-button-spin";
  }
  if (props.installed) {
    return "bi-arrow-clockwise";
  }
  return error.value ? "bi-exclamation-triangle" : "bi-download";
});
</script>

<template>
  <button v-bind="$attrs" type="button" :class="{'install-button-done': installed && !busy}" :disabled="!usable" v-tooltip="tooltip" @click.stop="install"><i class="bi" :class="icon"/><template v-if="!iconOnly">{{ label }}</template></button>
  <PackInstallDialog v-if="dialog === 'pack'" :source="source" :project-id="projectId" :title="title" :icon-url="iconUrl" :version-id="versionId" @close="dialog = null"/>
  <ContentInstallDialog v-else-if="dialog === 'content' && contentKind && contentSource" :kind="contentKind" :source="contentSource" :project-id="projectId" :title="title" :version-id="versionId" @close="dialog = null" @installed="emit('installed', $event)"/>
</template>

<style scoped>
.install-button-spin {
  display: inline-block;
  animation: install-button-spin 1s linear infinite;
}

@keyframes install-button-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
