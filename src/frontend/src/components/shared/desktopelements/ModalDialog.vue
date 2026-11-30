<script setup lang="ts">
import {vDraggable} from "../../../assets/zyneon/scripts/directives";

withDefaults(defineProps<{
  title?: string
  icon?: string
  wide?: boolean
  floating?: boolean
  fixed?: boolean
  draggable?: boolean
  closable?: boolean
  closeOnBackdrop?: boolean
}>(), {
  wide: false,
  floating: false,
  fixed: false,
  draggable: true,
  closable: true,
  closeOnBackdrop: true
});

const emit = defineEmits<{ (event: 'close'): void }>();
</script>

<template>
  <div class="zyn-modal-backdrop" :class="{floating, fixed}" @pointerdown.self="closeOnBackdrop && emit('close')">
    <div v-draggable="draggable" class="zyn-modal" :class="{wide}" role="dialog" aria-modal="true">
      <header v-if="title || $slots.header">
        <i v-if="icon" :class="icon"></i>
        <strong v-if="title">{{ title }}</strong>
        <slot name="header"></slot>
        <button v-if="closable" class="zyn-icon-btn" @click="emit('close')"><i class="icon-x"></i></button>
      </header>
      <slot></slot>
      <footer v-if="$slots.footer">
        <slot name="footer"></slot>
      </footer>
    </div>
  </div>
</template>
