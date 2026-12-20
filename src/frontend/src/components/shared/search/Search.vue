<script setup lang="ts">
import {useI18n} from "vue-i18n";
import { onBeforeUnmount, ref, watch } from "vue";
import DesktopSideMenu from "../DesktopSideMenu.vue";
import {useTabTitle} from "../../../assets/zyneon/scripts/tabs";
const { t } = useI18n();

const props = withDefaults(defineProps<{
  transition?: boolean
  opened?: boolean
  fix?: boolean
}>(), {
  transition: false,
  opened: false,
  fix: false,
});

type ViewType = "list" | "grid";
const VIEW_KEY = "nexapp.neo.settings.search.viewType";

/** @returns the view if the text names one, `null` otherwise */
const parseViewType = (value: string | null): ViewType | null => value === "grid" || value === "list" ? value : null;

const viewType = ref<ViewType>(
    parseViewType(new URLSearchParams(location.search).get("viewType"))
    ?? parseViewType(localStorage.getItem(VIEW_KEY))
    ?? "list"
);

const setViewType = (type_: ViewType) => {
  viewType.value = type_;
  localStorage.setItem(VIEW_KEY, type_);
};


const closable = ref(!props.fix);
const animate = ref(props.transition);
const show = ref(props.opened);
const showSearch = (show_:boolean) => {
  show.value = show_;
}

/** How long the closing animation of the search takes, in milliseconds; the page stays that long. */
const CLOSE_DURATION = 250;

/** `true` while the search fades out after it was closed. */
const closing = ref(false);
let closeTimer: number | undefined;

watch(show, (now, before) => {
  window.clearTimeout(closeTimer);
  closing.value = false;
  if (before && !now && animate.value) {
    closing.value = true;
    closeTimer = window.setTimeout(() => closing.value = false, CLOSE_DURATION);
  }
});

onBeforeUnmount(() => window.clearTimeout(closeTimer));

const namesTab = () => show.value && !props.fix;
useTabTitle(() => namesTab() ? t("pages.search.title") : null, () => namesTab() ? "icon-search" : null);

watch(() => props.opened, () => {
  animate.value = true;
  show.value = props.opened;
});

watch(() => props.transition, () => {
  animate.value = props.transition;
});

watch(() => props.fix, () => {
  closable.value = !props.fix;
});
</script>

<template>
  <div class="absolute z-2 flex justify" :class="[show ? 'search-header' : 'search-input', {animate, closing}]">
    <input type="text" class="zyn-input" :class="closable ? 'mr-8' : ''" @click="showSearch(true)" @input="showSearch(true)" :placeholder="t('pages.search.placeholder')">
    <button class="zyn-btn compact absolute right-0 hover-danger" v-if="show && closable" @click="showSearch(false)"><i class="bi bi-x-lg"/></button>
  </div>
  <div v-if="show || closing" class="search absolute left-0 top-0 w-full h-full z-1" :class="[animate ? 'animate' : '', {closing: closing && !show}]">
    <div class="search-layer"></div>
    <div class="flex h-full w-full overflow-hidden">
      <DesktopSideMenu class="h-full settings-menu small zyn-ov-brighter active" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
        <template #top>
          <div class="flex items-center">
            <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
              {{ t("pages.search.title") }}
            </strong>
          </div>
        </template>
        <template #center>
          <div class="flex flex-col h-full w-full pt-2 overflow-hidden overflow-y-auto" data-gamepad-zone="settings-menu" data-gamepad-tabs="page">

          </div>
        </template>
        <template #bottom>
          <div class="pt-2 pb-1">

          </div>
          <div class="py-2 pb-0" style="border-top: 1px solid var(--zyn-ov-brighter-200);">

          </div>
        </template>
      </DesktopSideMenu>
      <div class="w-full h-full overflow-hidden overflow-y-auto" data-gamepad-zone="search-results" data-gamepad-tabs="page">
        <div class="search-menu" :class="animate ? 'animate' : ''">
          <div class="zyn-segmented">
            <button :class="viewType === 'list' ? 'active' : ''" @click="setViewType('list')">
              <i class="bi bi-list-ul"/>
            </button>
            <button :class="viewType === 'grid' ? 'active' : ''" @click="setViewType('grid')">
              <i class="bi bi-grid"/>
            </button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* The same layers as the content area of the PrimaryFrame: background, the app layer, the body at half strength. */
.search {
  background: var(--zyn-background);
  overflow: hidden;
}

.search-menu {
  background: var(--zyn-background-bright);
  border-bottom: 1px solid var(--zyn-border);
  padding: 0.275rem;
}

.search.animate, .search-menu.animate {
  animation: fadeIn 0.25s ease forwards;
}

.search.closing {
  animation: fadeOut 0.25s ease forwards;
  pointer-events: none;
}

.search-header {
  top: 0.275rem;
  right: 0.275rem;

  .zyn-btn {
    top: -1px;
    scale: 0.95;
  }

  input {
    width: 24rem;
    margin-right: 2.25rem;
  }
}

.search-input {
  padding: 0.5rem;
  margin: 1rem;
  right: 0.75rem;

  input {
    width: 12rem;
  }
}

.search-header.animate {
  animation: moveIn 0.15s ease forwards;

  input {
    animation: widen 0.15s ease forwards;
  }
}

.search-input.closing {
  animation: moveOut 0.15s ease forwards;

  input {
    animation: shrink 0.15s ease forwards;
  }
}

.search-layer {
  position: absolute;
  inset: 0;
  z-index: -1;
  background: var(--zyn-background-app);
}

.search-layer::after {
  content: "";
  position: absolute;
  inset: 0;
  background: var(--zyn-background-body);
  opacity: 0.5;
}

@keyframes moveIn {
  from {
    padding: 0.5rem;
    margin: 1rem;
    right: 0.75rem;
  }

  to {
    padding: 0;
    margin: 0;
    top: 0.275rem;
    right: 0.275rem;
  }
}

@keyframes moveOut {
  from {
    padding: 0;
    margin: 0;
    top: 0.275rem;
    right: 0.275rem;
  }

  to {
    padding: 0.5rem;
    margin: 1rem;
    top: 0;
    right: 0.75rem;
  }
}

@keyframes shrink {
  from {
    width: 24rem;
  }

  to {
    width: 12rem;
  }
}

@keyframes fadeOut {
  from {
    opacity: 1;
  }

  to {
    opacity: 0;
  }
}

@keyframes widen {
  from {
    width: 12rem;
  }

  to {
    width: 24rem;
  }
}
</style>
