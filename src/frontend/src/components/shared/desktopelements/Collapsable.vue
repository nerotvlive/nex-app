<script setup lang="ts">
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
</script>

<template>
    <div class="collapsable flex flex-col h-full" :class="[disabled ? 'disabled' : '', active ? 'active' : '']" :style="{background: backgroundOverride, border: borderOverride}">
      <div class="collapsable-header px-3 pt-2" onclick="this.parentElement.classList.toggle('active')">
        <slot name="header"></slot>
        <i class="icon-chevron-down"></i>
      </div>
      <div class="content">
        <slot name="content"></slot>
      </div>
    </div>
</template>