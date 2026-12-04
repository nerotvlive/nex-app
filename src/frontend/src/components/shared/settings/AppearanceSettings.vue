<script setup lang="ts">
import {ref} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import LanguageChangerCard from "../desktopelements/LanguageChangerCard.vue";
import {ROUNDING_RANGE, SCALE_RANGE, ZyneonSettings} from "../../../assets/zyneon/scripts/settings.ts";

const { t } = useI18n();

const ACCENT_PRESETS = ["#8400FF", "#2563EB", "#0BE052", "#FFEA00", "#F97316", "#EF4444"];
const BACKGROUNDS = ["#131316", "#0b0b0d", "#18181b", "#1a1625", "#101820", "#1c1917"];

const appearance = ZyneonSettings.appearance;
const canChangeFrame = ZyneonSettings.canChangeFrame;
const nativeFrame = !ZyneonSettings.isBorderless;

// the scale is applied when the slider is released, a live change would resize the slider under the pointer
const scaleDraft = ref<number | null>(null);

const sameColor = (a: string, b: string) => a.toLowerCase() === b.toLowerCase();
const isCustom = (value: string, presets: string[]) => !presets.some(preset => sameColor(preset, value));
const inputValue = (event: Event) => (event.target as HTMLInputElement).value;
const inputChecked = (event: Event) => (event.target as HTMLInputElement).checked;

const glowColor = () => appearance.glow === "accent" ? appearance.accent : appearance.glow;

const commitScale = (event: Event) => {
  appearance.scale = Number(inputValue(event)) / 100;
  scaleDraft.value = null;
};

const typedPercent = (event: Event, min: number, max: number): number | null => {
  const value = parseFloat(inputValue(event).replace(",", "."));
  if (!Number.isFinite(value)) return null;
  return Math.min(max, Math.max(min, value)) / 100;
};

const commitTyped = (event: Event, min: number, max: number, apply: (value: number) => void, current: number) => {
  const value = typedPercent(event, min, max);
  if (value !== null) apply(value);
  (event.target as HTMLInputElement).value = String(Math.round((value ?? current) * 100));
};
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-palette flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.appearance.colors.title') }}</span>
          <button class="zyn-btn compact transparent" @click="ZyneonSettings.resetAppearance('accent', 'background', 'glow', 'glowStrength')">
            <i class="bi bi-arrow-counterclockwise"></i>
            <span>{{ t('pages.settings.appearance.reset') }}</span>
          </button>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.appearance.colors.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.colors.accent.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.colors.accent.description") }}</span>
            </p>
            <div class="flex gap-2 py-2">
              <button v-for="color in ACCENT_PRESETS" :key="color" class="swatch" :class="{active: sameColor(color, appearance.accent)}" :style="{background: color}" :title="color" @click="appearance.accent = color"></button>
              <label class="swatch custom" :class="{active: isCustom(appearance.accent, ACCENT_PRESETS)}" :style="isCustom(appearance.accent, ACCENT_PRESETS) ? {background: appearance.accent} : {}" :title="t('pages.settings.appearance.colors.custom')">
                <i class="bi bi-eyedropper"></i>
                <input type="color" :value="appearance.accent" @input="appearance.accent = inputValue($event)">
              </label>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.colors.background.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.colors.background.description") }}</span>
            </p>
            <div class="flex gap-2 py-2">
              <button v-for="color in BACKGROUNDS" :key="color" class="swatch" :class="{active: sameColor(color, appearance.background)}" :style="{background: color}" :title="color" @click="appearance.background = color"></button>
              <label class="swatch custom" :class="{active: isCustom(appearance.background, BACKGROUNDS)}" :style="isCustom(appearance.background, BACKGROUNDS) ? {background: appearance.background} : {}" :title="t('pages.settings.appearance.colors.custom')">
                <i class="bi bi-eyedropper"></i>
                <input type="color" :value="appearance.background" @input="appearance.background = inputValue($event)">
              </label>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.colors.glow.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.colors.glow.description") }}</span>
            </p>
            <div class="flex gap-4 py-2">
              <div class="flex gap-2 items-center justify-between">
                <button class="swatch zyn-bg-accent" :class="{active: appearance.glow === 'accent'}" :title="t('pages.settings.appearance.colors.accent.title')" @click="appearance.glow = 'accent'"></button>
                <label class="swatch custom" :class="{active: appearance.glow !== 'accent'}" :style="appearance.glow !== 'accent' ? {background: appearance.glow} : {}" :title="t('pages.settings.appearance.colors.custom')">
                  <i class="bi bi-eyedropper"></i>
                  <input type="color" :value="glowColor()" @input="appearance.glow = inputValue($event)">
                </label>
              </div>
              <div class="flex items-center justify-center">
                <input type="range" class="zyn-range w-40" min="0" max="100" step="1" :value="Math.round(appearance.glowStrength * 100)" @input="appearance.glowStrength = Number(inputValue($event)) / 100">
                <label class="value">
                  <input type="number" min="0" max="100" step="1" :value="Math.round(appearance.glowStrength * 100)" @change="commitTyped($event, 0, 100, value => appearance.glowStrength = value, appearance.glowStrength)" @keydown.enter="($event.target as HTMLInputElement).blur()">%
                </label>
              </div>
            </div>
          </div>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-window flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.appearance.display.title') }}</span>
          <button class="zyn-btn compact transparent" @click="ZyneonSettings.resetAppearance('scale', 'rounding', 'classicMenu')">
            <i class="bi bi-arrow-counterclockwise"></i>
            <span>{{ t('pages.settings.appearance.reset') }}</span>
          </button>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.appearance.display.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex justify-between border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.display.scale.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.display.scale.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="range" class="zyn-range w-40" :min="SCALE_RANGE.min * 100" :max="SCALE_RANGE.max * 100" step="5" :value="Math.round(appearance.scale * 100)" @input="scaleDraft = Number(inputValue($event)) / 100" @change="commitScale">
              <label class="value">
                <input type="number" :min="SCALE_RANGE.min * 100" :max="SCALE_RANGE.max * 100" step="1" :value="Math.round((scaleDraft ?? appearance.scale) * 100)" @change="commitTyped($event, SCALE_RANGE.min * 100, SCALE_RANGE.max * 100, value => appearance.scale = value, appearance.scale)" @keydown.enter="($event.target as HTMLInputElement).blur()">%
              </label>
            </div>
          </div>
          <div class="flex justify-between border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.display.borderRadiusMultiplier.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.display.borderRadiusMultiplier.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="range" class="zyn-range w-40" :min="ROUNDING_RANGE.min * 100" :max="ROUNDING_RANGE.max * 100" step="5" :value="Math.round(appearance.rounding * 100)" @input="appearance.rounding = Number(inputValue($event)) / 100">
              <label class="value">
                <input type="number" :min="ROUNDING_RANGE.min * 100" :max="ROUNDING_RANGE.max * 100" step="1" :value="Math.round(appearance.rounding * 100)" @change="commitTyped($event, ROUNDING_RANGE.min * 100, ROUNDING_RANGE.max * 100, value => appearance.rounding = value, appearance.rounding)" @keydown.enter="($event.target as HTMLInputElement).blur()">%
              </label>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row py-2" :class="{'border-b': canChangeFrame}">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.display.classicMenu.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.display.classicMenu.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" v-model="appearance.classicMenu">
            </div>
          </div>
          <div v-if="canChangeFrame" class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.display.nativeFrame.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.display.nativeFrame.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" :checked="nativeFrame" @change="ZyneonSettings.setNativeFrame(inputChecked($event))">
            </div>
          </div>
        </div>
      </div>
    </Card>
    <LanguageChangerCard/>
  </div>
</template>

<style scoped>
.swatch {
  position: relative;
  width: 1.9rem;
  height: 1.9rem;
  border-radius: 999px;
  cursor: pointer;
  outline: 2px solid transparent;
  outline-offset: 2px;
  box-shadow: inset 0 0 0 1px #ffffff26;
  transition: transform 0.15s ease, outline-color 0.15s ease;
}

.swatch:hover {
  transform: scale(1.08);
}

.swatch.active {
  outline-color: var(--zyn-foreground-alt);
}

.swatch.custom {
  display: flex;
  align-items: center;
  justify-content: center;
  background: conic-gradient(red, yellow, lime, aqua, blue, magenta, red);
  color: white;
  text-shadow: 0 1px 2px #000;
  overflow: hidden;
}

.swatch.custom.small {
  width: 1.6rem;
  height: 1.6rem;
}

.swatch input {
  position: absolute;
  inset: 0;
  opacity: 0;
  cursor: pointer;
}

.value {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  width: 3rem;
  font-size: 0.8rem;
  opacity: 0.75;
  font-variant-numeric: tabular-nums;
  cursor: text;
}

.value:focus-within {
  opacity: 1;
}

.value input {
  width: 100%;
  min-width: 0;
  padding: 0;
  border: none;
  outline: none;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: right;
  appearance: textfield;
  -moz-appearance: textfield;
}

.value input::-webkit-outer-spin-button,
.value input::-webkit-inner-spin-button {
  -webkit-appearance: none;
  margin: 0;
}
</style>
