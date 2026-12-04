<script setup lang="ts">
import {ref, watchEffect} from "vue";
import {playerTexture, playerTextureRevision, renderSkull} from "../../../assets/zyneon/scripts/skineditor/heads.ts";

const props = withDefaults(defineProps<{
  /** The profile id of the player, preferred over `username`. */
  uuid?: string | null
  /** The name of the player, used without `uuid`. */
  username?: string | null
  /** Width and height in pixels. */
  size?: number
  /** Draws a drop shadow around the head. */
  shadow?: boolean
  /** Rotation of the head in degrees, positive turns it to the right. */
  rotation?: number
}>(), {
  uuid: null,
  username: null,
  size: 64,
  shadow: false,
  rotation: 45
});

const source = ref<string | null>(null);

watchEffect(async (onCleanup) => {
  let cancelled = false;
  onCleanup(() => cancelled = true);
  void playerTextureRevision.value;
  const scale = Math.max(1, Math.round(window.devicePixelRatio || 1));
  const size = props.size * scale;
  try {
    const texture = await playerTexture({uuid: props.uuid, username: props.username});
    if (!cancelled) source.value = renderSkull(texture, size, props.rotation, props.shadow);
  } catch {
    if (!cancelled) source.value = null;
  }
});
</script>

<template>
  <img v-if="source" :src="source" :width="size" :height="size" class="skin-skull" :alt="username ?? ''" draggable="false">
  <span v-else class="skin-skull skin-placeholder" :style="{width: size + 'px', height: size + 'px'}"></span>
</template>

<style scoped>
.skin-skull {
  display: inline-block;
  flex-shrink: 0;
  image-rendering: pixelated;
}

.skin-placeholder {
  border-radius: 0.25rem;
  background: var(--zyn-ov-brighter-100);
}
</style>
