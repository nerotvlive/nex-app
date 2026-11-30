<script setup lang="ts">
const props = withDefaults(
    defineProps<{
      backgroundOverride?: string
      borderOverride?: string
      disabled?: boolean
    }>(),
    {
      backgroundOverride: "var(--zyn-ov-brighter-200)",
      borderOverride: "1px solid var(--zyn-ov-brighter-200)",
      disabled: false
    }
)
</script>

<template>
  <div class="card zyn-br-md shadow-lg zyn-glass" :style="{background: backgroundOverride, border: borderOverride}">
    <div class="h-full flex-1 grow">
      <slot></slot>
    </div>
  </div>
</template>