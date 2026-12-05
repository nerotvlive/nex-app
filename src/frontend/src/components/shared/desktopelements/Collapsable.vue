<script setup lang="ts">
import {ref, watch} from "vue";
import '../../../assets/zyneon/css/components/desktop-element-collapsable.css';

const props = withDefaults(
    defineProps<{
      /** A CSS background. */
      backgroundOverride?: string
      /** A CSS border. */
      borderOverride?: string
      /** Shows the collapsable as disabled. */
      disabled?: boolean,
      /** Starts expanded. */
      active?: boolean
    }>(),
    {
      backgroundOverride: "var(--zyn-ov-brighter-100)",
      borderOverride: "",
      disabled: false,
      active: false
    }
)

const expanded = ref(props.active);
watch(() => props.active, value => expanded.value = value);

const toggle = () => {
  if (!props.disabled) expanded.value = !expanded.value;
};
</script>

<template>
    <div class="collapsable flex flex-col h-full" :class="[disabled ? 'disabled' : '', expanded ? 'active' : '']" :style="{background: backgroundOverride, border: borderOverride}">
      <div class="collapsable-header px-3 pt-2" role="button" :tabindex="disabled ? -1 : 0" :aria-expanded="expanded" :aria-disabled="disabled" @click="toggle" @keydown.enter.prevent="toggle" @keydown.space.prevent="toggle">
        <slot name="header"></slot>
        <i class="icon-chevron-down"></i>
      </div>
      <div class="content">
        <slot name="content"></slot>
      </div>
    </div>
</template>