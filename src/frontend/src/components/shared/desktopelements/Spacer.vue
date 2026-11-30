<script setup lang="ts">
defineProps<{
  width?: string
  height?: string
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