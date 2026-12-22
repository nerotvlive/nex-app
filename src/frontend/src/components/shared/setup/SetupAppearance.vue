<script setup lang="ts">
import {ref} from "vue";
import {useI18n} from "vue-i18n";
import {ANIMATION_LEVELS, ROUNDING_RANGE, SCALE_RANGE, ZyneonSettings} from "../../../assets/zyneon/scripts";
import SetupHeading from "./SetupHeading.vue";

const {t} = useI18n();

/** The accent colors to pick from, like in the appearance settings. */
const ACCENT_PRESETS = ["#8400FF", "#2563EB", "#0BE052", "#FFEA00", "#F97316", "#EF4444"];

/** The appearance settings, changed directly. */
const appearance = ZyneonSettings.appearance;

/** The scale while the slider is moved; it is applied on release, a live change would resize the slider under the pointer. */
const scaleDraft = ref<number | null>(null);

/**
 * Applies the scale the slider was released at.
 *
 * @param event the change event of the slider
 */
const commitScale = (event: Event) => {
  appearance.scale = Number((event.target as HTMLInputElement).value) / 100;
  scaleDraft.value = null;
};

/**
 * @param a a hex color
 * @param b another hex color
 * @returns `true` if both are the same color
 */
const sameColor = (a: string, b: string) => a.toLowerCase() === b.toLowerCase();
</script>

<template>
  <div class="flex flex-col gap-6">
    <SetupHeading icon="bi-sliders" :title="t('pages.setup.appearance.title')" :description="t('pages.setup.appearance.description')"/>
    <div class="flex flex-col gap-2">
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.setup.appearance.accent') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.appearance.accentHint') }}</span></span>
        <span class="flex items-center gap-2">
          <button v-for="color in ACCENT_PRESETS" :key="color" type="button" class="swatch" :class="{active: sameColor(color, appearance.accent)}" :style="{background: color}" :aria-label="color" :aria-pressed="sameColor(color, appearance.accent)" @click="appearance.accent = color"></button>
          <label class="swatch custom" :class="{active: !ACCENT_PRESETS.some(color => sameColor(color, appearance.accent))}" :style="{background: appearance.accent}" v-tooltip="t('pages.setup.appearance.customAccent')"><i class="bi bi-eyedropper"></i><input type="color" class="sr-only" :value="appearance.accent" @input="appearance.accent = ($event.target as HTMLInputElement).value"></label>
        </span>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.settings.appearance.display.scale.title') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.appearance.scaleHint') }}</span></span>
        <span class="flex items-center gap-2"><input type="range" class="zyn-range w-40" :min="SCALE_RANGE.min * 100" :max="SCALE_RANGE.max * 100" step="5" :value="Math.round((scaleDraft ?? appearance.scale) * 100)" :aria-label="t('pages.settings.appearance.display.scale.title')" @input="scaleDraft = Number(($event.target as HTMLInputElement).value) / 100" @change="commitScale"><span class="percent text-sm opacity-75">{{ Math.round((scaleDraft ?? appearance.scale) * 100) }}%</span></span>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.settings.appearance.display.borderRadiusMultiplier.title') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.appearance.roundingHint') }}</span></span>
        <span class="flex items-center gap-2"><input type="range" class="zyn-range w-40" :min="ROUNDING_RANGE.min * 100" :max="ROUNDING_RANGE.max * 100" step="5" :value="Math.round(appearance.rounding * 100)" :aria-label="t('pages.settings.appearance.display.borderRadiusMultiplier.title')" @input="appearance.rounding = Number(($event.target as HTMLInputElement).value) / 100"><span class="percent text-sm opacity-75">{{ Math.round(appearance.rounding * 100) }}%</span></span>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.settings.appearance.personal.animations.title') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.appearance.animationsHint') }}</span></span>
        <span class="segmented flex zyn-br-md p-1 gap-1" role="radiogroup" :aria-label="t('pages.settings.appearance.personal.animations.title')">
          <button v-for="level in ANIMATION_LEVELS" :key="level" type="button" role="radio" class="zyn-btn compact" :class="appearance.animations === level ? 'accent' : 'transparent'" :aria-checked="appearance.animations === level" @click="appearance.animations = level">{{ t('pages.settings.appearance.personal.animations.' + level) }}</button>
        </span>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.settings.appearance.personal.transparency.title') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.appearance.transparencyHint') }}</span></span>
        <input type="checkbox" class="zyn-switch" :checked="appearance.transparency" :aria-label="t('pages.settings.appearance.personal.transparency.title')" @change="appearance.transparency = ($event.target as HTMLInputElement).checked">
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.settings.appearance.personal.shadows.title') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.appearance.shadowsHint') }}</span></span>
        <input type="checkbox" class="zyn-switch" :checked="appearance.shadows" :aria-label="t('pages.settings.appearance.personal.shadows.title')" @change="appearance.shadows = ($event.target as HTMLInputElement).checked">
      </div>
    </div>
    <p class="text-sm opacity-50"><i class="bi bi-info-circle mr-1"></i>{{ t('pages.setup.appearance.more') }}</p>
  </div>
</template>

<style scoped>
.swatch {
  width: 1.75rem;
  height: 1.75rem;
  border-radius: 50%;
  border: 2px solid transparent;
  outline: 2px solid transparent;
  outline-offset: 2px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  cursor: pointer;
  transition: transform 0.2s ease, outline-color 0.2s ease;
}

.swatch:hover {
  transform: scale(1.12);
}

.swatch.active {
  outline-color: var(--zyn-foreground);
}

.percent {
  min-width: 2.75rem;
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.segmented {
  background: var(--zyn-ov-darker-200);
}
</style>
