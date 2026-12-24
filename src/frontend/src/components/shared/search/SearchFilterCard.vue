<script setup lang="ts">
import {ref} from "vue";
import Card from "../desktopelements/Card.vue";
import type {FilterOption} from "../../../assets/zyneon/scripts/search";

/** A source as the card needs it to mark options that not every source has. */
interface SourceDot {
  id: string
  name: string
  color: string
}

const props = withDefaults(defineProps<{
  /** The title of the card. */
  title: string
  /** The options to show. */
  options: FilterOption[]
  /** The keys of the selected options. */
  selected: string[]
  /** `true` if the card is unfolded. */
  open: boolean
  /** Unfolds the card although `open` is `false`, for example while the filters are searched. */
  forceOpen?: boolean
  /** The active sources; options that only some of them have get a dot per source that has them. */
  sources?: SourceDot[]
  /** The most height of the list in rem, `0` for no limit. */
  maxHeight?: number
}>(), {
  forceOpen: false,
  sources: () => [],
  maxHeight: 0,
});

const emit = defineEmits<{
  (e: "update:open", value: boolean): void
  (e: "toggle", key: string): void
}>();

/** `true` while the mouse is over the card. */
const hovered = ref(false);

/** @returns `true` if the card shows its options */
const isOpen = (): boolean => props.open || props.forceOpen;

/**
 * @param option an option
 * @returns the sources that have the option, empty if all active sources have it
 */
const dotsOf = (option: FilterOption): SourceDot[] => {
  if (props.sources.length < 2) {
    return [];
  }
  const having: SourceDot[] = props.sources.filter((source: SourceDot) => option.values[source.id as keyof FilterOption["values"]] !== undefined);
  return having.length === props.sources.length ? [] : having;
};
</script>

<template>
  <Card class="filter-card" :background-override="!isOpen() && hovered ? 'var(--zyn-ov-brighter-200)' : undefined" @mouseenter="hovered = true" @mouseleave="hovered = false">
    <div class="flex flex-col p-2 pt-0.75" :class="{'pb-0.75': !isOpen()}">
      <button class="filter-head" type="button" :aria-expanded="isOpen()" @click="emit('update:open', !open)">
        <strong>{{ title }}</strong>
        <span class="flex items-center gap-2">
          <span v-if="selected.length > 0" class="filter-count">{{ selected.length }}</span>
          <i class="icon-chevron-down filter-caret" :class="{open: isOpen()}"/>
        </span>
      </button>
      <div class="filter-body" :class="{open: isOpen()}">
        <div class="filter-inner" :class="{scrolls: maxHeight > 0}">
          <div class="filter-list flex flex-col gap-1" :class="{scrolls: maxHeight > 0}" :style="maxHeight > 0 ? {maxHeight: maxHeight + 'rem'} : undefined">
            <div v-for="option in options" :key="option.key" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center">
              <span class="flex items-center gap-2 min-w-0">
                <i v-for="dot in dotsOf(option)" :key="dot.id" class="filter-dot" :style="{background: dot.color}" v-tooltip="dot.name"/>
                <span class="filter-label">{{ option.label }}</span>
              </span>
              <input type="checkbox" class="zyn-switch" :checked="selected.includes(option.key)" @change="emit('toggle', option.key)">
            </div>
          </div>
        </div>
      </div>
    </div>
  </Card>
</template>

<style scoped>
.filter-card {
  flex-shrink: 0;
  transition: background 0.15s ease;
}

.filter-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  padding: 0;
  background: transparent;
  border: none;
  cursor: pointer;
  color: inherit;
  font: inherit;
  text-align: left;
}

.filter-count {
  min-width: 1.1rem;
  padding: 0 0.3rem;
  border-radius: 999px;
  background: var(--zyn-accent);
  color: #fff;
  font-size: 0.65rem;
  line-height: 1.1rem;
  text-align: center;
}

.filter-caret {
  font-size: 0.7rem;
  opacity: 0.7;
  transition: transform 0.2s ease;
}

.filter-caret.open {
  transform: rotate(180deg);
}

.filter-body {
  display: grid;
  grid-template-rows: 0fr;
  transition: grid-template-rows 0.2s ease;
}

.filter-body.open {
  grid-template-rows: 1fr;
}

.filter-inner {
  overflow: hidden;
  min-height: 0;
}

.filter-list {
  overflow-y: auto;
  margin-top: 0.25rem;
}

.filter-inner.scrolls {
  margin-right: -0.5rem;
}

.filter-list.scrolls {
  scrollbar-gutter: stable;
  padding-right: 3px;
}

.filter-list.scrolls::-webkit-scrollbar {
  width: 5px;
}

.filter-list.scrolls::-webkit-scrollbar-thumb {
  border-width: 1px;
}

.filter-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.filter-dot {
  display: inline-block;
  width: 0.45rem;
  height: 0.45rem;
  border-radius: 50%;
  flex-shrink: 0;
}
</style>
