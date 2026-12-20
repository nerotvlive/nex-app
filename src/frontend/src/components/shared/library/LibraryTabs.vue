<script setup lang="ts">
/** A tab of the bar. */
export interface LibraryTab {
  /** Identifies the tab, it is the value of `v-model`. */
  id: string;
  /** The Bootstrap icon, for example `bi-gear`. */
  icon: string;
  /** The translated name, it is hidden on narrow windows. */
  label: string;
}

defineProps<{
  /** The tabs, in the order they are shown. */
  tabs: readonly LibraryTab[];
}>();

/** The id of the tab that is shown. */
const active = defineModel<string>({required: true});
</script>

<template>
  <div class="shrink-0 border-b" style="border-bottom-color: var(--zyn-border)">
    <div class="zyn-library-tabs text-sm" role="tablist">
      <button v-for="tab in tabs" :key="tab.id" role="tab" :class="{active: active === tab.id}"
              :aria-selected="active === tab.id" :aria-label="tab.label" @click="active = tab.id">
        <i class="bi" :class="tab.icon"/>
        <span class="hidden xl:block">{{ tab.label }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.zyn-library-tabs {
  display: flex;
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
</style>
