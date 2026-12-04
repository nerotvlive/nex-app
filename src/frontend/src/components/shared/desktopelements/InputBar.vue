<script setup lang="ts">
import '../../../assets/zyneon/css/components/desktop-element-input.css';
defineProps<{
  /** The CSS background colour. */
  background: string
  /** The placeholder of the input. */
  placeholder?: string
}>()
</script>

<template>
  <div>
    <div class="input-element px-0 py-0 zyn-br-sm flex" style="font-size: 0.8rem" :style="{ backgroundColor: background }">
      <slot name="start"></slot>
      <slot name="center">
        <input type="text" class="input text-lg" :placeholder="placeholder"/>
      </slot>
      <slot name="end"></slot>
    </div>
  </div>
</template>