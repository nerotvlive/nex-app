<script setup lang="ts">
import Card from "./Card.vue";
import {vDraggable} from "../../../assets/zyneon/scripts";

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
  <div class="zyn-modal-backdrop settings" :class="{floating, fixed}" @pointerdown.self="closeOnBackdrop && emit('close')">
    <Card v-draggable="draggable" background-override="var(--zyn-surface)" class="zyn-modal" :class="{wide}" role="dialog" aria-modal="true" border-override="none">
      <div class="p-2 px-4">
        <div v-if="title || $slots.header || closable">
          <div class="zyn-modal-header">
            <i v-if="icon" :class="icon"></i>
            <strong v-if="title">{{ title }}</strong>
            <slot name="header"></slot>
            <button v-if="closable" class="zyn-icon-btn small" @click="emit('close')"><i class="icon-x"></i></button>
          </div>
        </div>
        <div>
          <div class="zyn-modal-content">
            <slot></slot>
          </div>
        </div>
        <div v-if="$slots.footer">
          <div class="zyn-modal-footer">
            <slot name="footer"></slot>
          </div>
        </div>
      </div>
    </Card>
  </div>
</template>
