<script setup lang="ts">
import {computed, inject} from "vue";
import {useI18n} from "vue-i18n";
import {INSTANCE_LAUNCHER, joinsWorlds, useInstances, type LocalInstance} from "../../../../assets/zyneon/scripts/instances";

const props = withDefaults(defineProps<{
  /** The id of the instance. */
  instance: string;
  /** The world folder to open, `null` for a server. */
  world?: string | null;
  /** The server address to join, `null` for a world. */
  server?: string | null;
}>(), {world: null, server: null});

const {t} = useI18n();
const launcher = inject(INSTANCE_LAUNCHER, null);
const {instances} = useInstances();

/** @returns the instance */
const selected = computed<LocalInstance | undefined>(() => instances.value.find((entry: LocalInstance) => entry.id === props.instance));

/** @returns `true` if the Minecraft version of the instance can join this directly */
const supported = computed<boolean>(() => props.server !== null || joinsWorlds(selected.value?.minecraftVersion ?? ""));

/** Starts the instance and joins the world or server. */
const join = (): void => {
  if (props.server !== null) {
    launcher?.launch({server: props.server});
  } else if (props.world !== null) {
    launcher?.launch({world: props.world});
  }
};
</script>

<template>
  <button v-if="launcher && supported" type="button" class="zyn-btn compact transparent" :disabled="launcher.busy.value" v-tooltip="launcher.busy.value ? t('pages.library.instance.content.joinBusy') : t(server !== null ? 'pages.library.instance.content.joinServer' : 'pages.library.instance.content.joinWorld')" @click="join"><i class="bi bi-play-fill"></i></button>
</template>
