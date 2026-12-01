<script setup lang="ts">
import CardStructured from "./CardStructured.vue";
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
  closeOnBackdrop: false
});

const emit = defineEmits<{ (event: 'close'): void }>();
</script>

<template>
  <div class="zyn-modal-backdrop" :class="{floating, fixed}" @pointerdown.self="closeOnBackdrop && emit('close')">
    <CardStructured v-draggable="draggable" background-override="var(--zyn-surface)" class="zyn-modal" :class="{wide}" role="dialog" aria-modal="true">
      <template v-if="title || $slots.header || closable" #header>
        <div class="zyn-modal-header">
          <i v-if="icon" :class="icon"></i>
          <strong v-if="title">{{ title }}</strong>
          <slot name="header"></slot>
          <button v-if="closable" class="zyn-icon-btn small" @click="emit('close')"><i class="icon-x"></i></button>
        </div>
      </template>
      <template #content>
        <div class="zyn-modal-content">
          <slot></slot>
        </div>
      </template>
      <template v-if="$slots.footer" #footer>
        <div class="zyn-modal-footer">
          <slot name="footer"></slot>
        </div>
      </template>
    </CardStructured>
  </div>
</template>
