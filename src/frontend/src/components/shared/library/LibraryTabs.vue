<script setup lang="ts">
/** A tab of the bar. */
export interface LibraryTab {
  /** Identifies the tab, it is the value of `v-model`. */
  id: string;
  /** The Lucide icon class, for example `icon-settings`. */
  icon: string;
  /** The translated name, it is hidden on narrow windows. */
  label: string;
  /** Shows a close button that emits `close`. */
  closable?: boolean;
  /** Shows a pulsing dot, for something that runs right now. */
  live?: boolean;
}

const props = defineProps<{
  /** The tabs, in the order they are shown. */
  tabs: readonly LibraryTab[];
  /** Shows the names also on narrow windows. */
  labels?: boolean;
  /** Disables the top border */
  disableTopBorder?: boolean
}>();

const emit = defineEmits<{
  /** A close button of a tab was clicked. */
  close: [id: string];
}>();

/** The id of the tab that is shown. */
const active = defineModel<string>({required: true});
</script>

<template>
  <div class="shrink-0 border-b" :class="{ 'border-t': !props.disableTopBorder }" style="border-bottom-color: var(--zyn-border)">
    <div class="zyn-library-tabs text-sm" role="tablist">
      <button v-for="tab in tabs" :key="tab.id" role="tab" :class="{active: active === tab.id}" :aria-selected="active === tab.id" :aria-label="tab.label" @click="active = tab.id">
        <i :class="tab.icon"/>
        <span :class="labels ? 'block' : 'hidden xl:block'">{{ tab.label }}</span>
        <span v-if="tab.live" class="tab-live" aria-hidden="true"></span>
        <span v-if="tab.closable" class="tab-close" role="button" tabindex="0" :aria-label="tab.label" @click.stop="emit('close', tab.id)" @keydown.enter.stop="emit('close', tab.id)"><i class="icon-x"/></span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.zyn-library-tabs {
  display: flex;
  overflow-x: auto;
  scrollbar-width: thin;
  background: var(--zyn-ov-brighter-100);

  button {
    display: flex;
    gap: 0.33rem;
    padding: calc(0.4rem + 2px) 1rem 0.4rem 1rem;
    border-bottom: 2px solid transparent;
    transition: all 0.1s ease;

    &:hover {
      background: var(--zyn-ov-brighter);
      color: var(--zyn-foreground-alt);
      cursor: pointer;
    }

    &.active {
      background: var(--zyn-ov-brighter-100);
      color: var(--zyn-foreground-alt);
      border-bottom: 2px solid var(--zyn-accent-alt);
      cursor: unset;
    }
  }
}
.zyn-library-tabs button {
  flex-shrink: 0;
  align-items: center;
  white-space: nowrap;
}

.tab-live {
  width: 0.45rem;
  height: 0.45rem;
  border-radius: 50%;
  background: var(--zyn-text-success-alt, #3ad07a);
  animation: tab-live 1.6s ease-in-out infinite;
}

@keyframes tab-live {
  50% {
    opacity: 0.35;
  }
}

.tab-close {
  display: inline-flex;
  margin-right: -0.5rem;
  padding: 0 0.15rem;
  border-radius: var(--zyn-br-sm, 0.375rem);
  opacity: 0.6;
}

.tab-close:hover {
  opacity: 1;
  background: var(--zyn-ov-darker-200);
}
</style>
