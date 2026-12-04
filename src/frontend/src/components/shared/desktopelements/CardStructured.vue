<script setup lang="ts">
import Card from "./Card.vue";
import SpacerHorizontal from "./SpacerHorizontal.vue";

const props = withDefaults(
    defineProps<{
      /** A CSS background. */
      backgroundOverride?: string
      /** A CSS border. */
      borderOverride?: string
      /** Passed on to `Card`. */
      disabled?: boolean
      /** A CSS padding for header, content and footer, overridden by `paddingX` and `paddingY`. */
      cardPadding?: string
      /** The horizontal padding of header, content and footer. */
      paddingX?: string
      /** The vertical padding of header, content and footer. */
      paddingY?: string
    }>(),
    {
      backgroundOverride: "var(--zyn-ov-brighter-100)",
      borderOverride: "none",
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
      <div v-if="$slots.header" class="header" :style="{padding: cardPadding, paddingTop: paddingY, paddingBottom: paddingY, paddingLeft: paddingX, paddingRight: paddingX}">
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