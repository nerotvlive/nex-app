<script setup lang="ts">
defineProps<{
  /** A CSS width. */
  width?: string
  /** A CSS height. */
  height?: string
  /** Unused. */
  color?: string
}>()
</script>

<template>
  <div>
    <div class="spacer w-4 h-4 relative bg-transparent" :style="{ height: height, width: width }">
      <slot></slot>
    </div>
  </div>
</template>