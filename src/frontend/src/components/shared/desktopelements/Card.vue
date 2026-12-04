<script setup lang="ts">
const props = withDefaults(
    defineProps<{
      /** A CSS background. */
      backgroundOverride?: string
      /** A CSS border. */
      borderOverride?: string
      /** Currently without effect. */
      disabled?: boolean
    }>(),
    {
      backgroundOverride: "var(--zyn-ov-brighter-100)",
      borderOverride: "none",
      disabled: false
    }
)
</script>

<template>
  <div class="card shadow-lg zyn-glass" :style="{background: backgroundOverride, border: borderOverride}">
    <div class="h-full flex-1 grow">
      <slot></slot>
    </div>
  </div>
</template>