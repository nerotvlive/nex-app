<script setup lang="ts">
import '../../../assets/zyneon/css/components/desktop-element-spacer.css';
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