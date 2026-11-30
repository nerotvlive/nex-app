<script setup lang="ts">
defineProps<{
  background: string
}>()
</script>

<template>
  <div>
      <div class="badge px-3 py-0 zyn-br-sm" style="font-size: 0.8rem" :style="{ backgroundColor: background }">
        <slot></slot>
      </div>
  </div>
</template>