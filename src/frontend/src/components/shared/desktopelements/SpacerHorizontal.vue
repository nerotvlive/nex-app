<script setup lang="ts">
import Spacer from "./Spacer.vue";
defineProps<{
  /** A CSS width. */
  width?: string
  /** A CSS height. */
  height?: string
  /** The colour of the line. */
  color?: string
}>()
</script>

<template>
  <Spacer width="100%" height="fit-content" :style="{ height: height, width: width, color: color }">
    <slot>
      <div class="spacer-horizontal">
        <hr style="color: var(--zyn-ov-brighter-300);" :style="{ backgroundColor: color }">
      </div>
    </slot>
  </Spacer>
</template>