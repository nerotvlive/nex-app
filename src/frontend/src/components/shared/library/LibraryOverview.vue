<script setup lang="ts">
const emit = defineEmits<{
  open: [id: string];
  newInstance: [];
  seeInstances: [];
}>();
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full h-full">
    <div class="flex flex-col gap-2 p-4 w-full h-full text-center justify-center items-center zyn-text-danger-alt text-6xl">
      <i class="bi bi-exclamation-triangle-fill"></i> W.I.P.
    </div>
  </div>
</template>

<style scoped>
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
  gap: 0.75rem;
}

.entry {
  cursor: pointer;
}

.icon {
  background: var(--zyn-ov-brighter-200);
}
</style>
