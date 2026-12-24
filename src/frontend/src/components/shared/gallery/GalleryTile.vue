<script setup lang="ts">
defineProps<{
  /** The preview picture, `null` while it is loading or missing. */
  src: string | null;
  /** The alternative text of the picture. */
  alt: string;
  /** The text below the picture, for example when it was taken, empty for none. */
  caption?: string;
}>();

const emit = defineEmits<{
  /** The picture was clicked, the viewer should open it. */
  open: [];
}>();
</script>

<template>
  <div class="gallery-tile zyn-br-md">
    <button type="button" class="gallery-picture" :aria-label="alt" @click="emit('open')">
      <img v-if="src" :src="src" :alt="alt" draggable="false" decoding="async" loading="lazy">
      <i v-else class="icon-image opacity-30"></i>
    </button>
    <div v-if="caption || $slots.default" class="gallery-caption">
      <span class="truncate grow">{{ caption }}</span>
      <slot></slot>
    </div>
  </div>
</template>

<style scoped>
.gallery-tile {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
}

.gallery-picture {
  display: flex;
  align-items: center;
  justify-content: center;
  aspect-ratio: 16 / 9;
  padding: 0;
  border: none;
  background: var(--zyn-ov-darker-200);
  cursor: zoom-in;
  overflow: hidden;
}

.gallery-picture img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.2s ease;
}

.gallery-picture:hover img {
  transform: scale(1.04);
}

.gallery-caption {
  display: flex;
  align-items: center;
  gap: 0.25rem;
  min-height: 2rem;
  padding: 0.15rem 0.25rem 0.15rem 0.6rem;
  font-size: 0.75rem;
  opacity: 0.8;
}

.gallery-caption span {
  flex: 1 1 auto;
}
</style>
