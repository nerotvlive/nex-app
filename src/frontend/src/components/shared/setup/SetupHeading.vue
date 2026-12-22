<script setup lang="ts">
defineProps<{
  /** The Bootstrap icon class, for example `bi-palette`. */
  icon: string
  /** The heading. */
  title: string
  /** The text below the heading. */
  description: string
}>();
</script>

<template>
  <div class="heading flex items-start gap-4">
    <i class="bi heading-icon flex justify-center items-center zyn-br-md text-2xl w-12 h-12 shrink-0 zyn-bg-accent-trans" :class="icon"></i>
    <div class="flex flex-col gap-1">
      <h2 class="text-2xl font-bold">{{ title }}</h2>
      <p class="opacity-70">{{ description }}</p>
    </div>
  </div>
</template>

<style scoped>
.heading-icon {
  animation: heading-pop 0.6s cubic-bezier(0.34, 1.56, 0.64, 1) both;
  animation-delay: 0.1s;
}

@keyframes heading-pop {
  from {
    opacity: 0;
    transform: scale(0.4) rotate(-12deg);
  }
  to {
    opacity: 1;
    transform: scale(1) rotate(0);
  }
}
</style>
