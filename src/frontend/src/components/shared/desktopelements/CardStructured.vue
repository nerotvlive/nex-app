<script setup lang="ts">
import '../../../assets/zyneon/css/components/desktop-element-card-structured.css';
import Card from "./Card.vue";
import SpacerHorizontal from "./SpacerHorizontal.vue";

const props = withDefaults(
    defineProps<{
      backgroundOverride?: string
      borderOverride?: string
      disabled?: boolean
      cardPadding?: string
      paddingX?: string
      paddingY?: string
    }>(),
    {
      backgroundOverride: "var(--zyn-ov-brighter-200)",
      borderOverride: "1px solid var(--zyn-ov-brighter-200)",
      disabled: false,
      cardPadding: "",
      paddingX: "0.667rem",
      paddingY: "0.334rem"
    }
)
</script>

<template>
  <Card :backgroundOverride="backgroundOverride" :borderOverride="borderOverride" :disabled="disabled">
    <div class="structured-card flex flex-col h-full items-between">
      <div class="header" :style="{padding: cardPadding, paddingTop: paddingY, paddingBottom: paddingY, paddingLeft: paddingX, paddingRight: paddingX}">
        <slot name="header"></slot>
        <SpacerHorizontal></SpacerHorizontal>
      </div>
      <div class="content" :style="{padding: cardPadding, paddingTop: paddingY, paddingBottom: paddingY, paddingLeft: paddingX, paddingRight: paddingX}">
        <slot name="content"></slot>
      </div>
      <div class="footer mt-auto flex h-full flex-1 grow items-end" :style="{padding: cardPadding, paddingTop: paddingY, paddingBottom: paddingY, paddingLeft: paddingX, paddingRight: paddingX}">
        <slot name="footer"></slot>
      </div>
    </div>
  </Card>
</template>