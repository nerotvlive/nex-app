<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import {ANIMATION_LEVELS, type Theme, ZyneonSettings} from "../../../assets/zyneon/scripts";
import SetupHeading from "./SetupHeading.vue";

const {t} = useI18n();

/** The themes the setup offers, dark ones first; all others are in the appearance settings. */
const SETUP_THEMES = ["neoAmethyst", "neoTeal", "neoOcean", "neoMint", "legacy", "monochrome", "light", "pinkCloud"];

/** The accent colors to pick from, like in the appearance settings. */
const ACCENT_PRESETS = ["#8400FF", "#2563EB", "#0BE052", "#FFEA00", "#F97316", "#EF4444"];

const appearance = ZyneonSettings.appearance;

/** The offered themes in their order. */
const themes = computed<Theme[]>(() => SETUP_THEMES.map(id => ZyneonSettings.themes.find(theme => theme.id === id)).filter((theme): theme is Theme => !!theme));

/** The theme that matches the appearance, `null` after own changes. */
const activeTheme = computed(() => ZyneonSettings.activeTheme);

/**
 * @param theme a theme
 * @returns its name in the language of the app
 */
const themeName = (theme: Theme) => theme.builtIn ? t(`pages.settings.appearance.themes.builtIn.${theme.id}`) : theme.name;

/**
 * @param theme a theme
 * @returns the style of its preview: its background with its glow, its text color and its corners
 */
const preview = (theme: Theme) => {
  const glow = theme.values.glow === "accent" ? theme.values.accent : theme.values.glow;
  const strength = Math.round(theme.values.glowStrength * 100);
  return {
    background: `radial-gradient(circle at bottom right, color-mix(in srgb, ${glow} ${Math.max(strength, 25)}%, transparent) 0%, ${theme.values.background} 85%)`,
    color: theme.values.foreground,
    borderRadius: `${0.6 * theme.values.rounding}rem`
  };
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
    <SetupHeading icon="bi-palette" :title="t('pages.setup.appearance.title')" :description="t('pages.setup.appearance.description')"/>
    <div class="themes">
      <button v-for="(theme, index) in themes" :key="theme.id" type="button" class="theme flex flex-col gap-2 text-left" :class="{active: activeTheme?.id === theme.id}" :style="{'--index': index}" :aria-pressed="activeTheme?.id === theme.id" @click="ZyneonSettings.applyTheme(theme)">
        <span class="theme-preview flex flex-col justify-between p-3" :style="preview(theme)">
          <span class="flex items-center gap-1"><span class="theme-bar" :style="{background: theme.values.accent}"></span><span class="theme-bar short" :style="{background: theme.values.foreground}"></span></span>
          <span class="flex items-end justify-between"><span class="text-lg font-bold">Aa</span><span class="theme-check flex items-center justify-center" :style="{background: theme.values.accent}"><i class="bi bi-check-lg"></i></span></span>
        </span>
        <span class="truncate text-sm px-1">{{ themeName(theme) }}</span>
      </button>
    </div>
    <div class="flex flex-col gap-2">
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.setup.appearance.accent') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.appearance.accentHint') }}</span></span>
        <span class="flex items-center gap-2">
          <button v-for="color in ACCENT_PRESETS" :key="color" type="button" class="swatch" :class="{active: sameColor(color, appearance.accent)}" :style="{background: color}" :aria-label="color" :aria-pressed="sameColor(color, appearance.accent)" @click="appearance.accent = color"></button>
          <label class="swatch custom" :class="{active: !ACCENT_PRESETS.some(color => sameColor(color, appearance.accent))}" :style="{background: appearance.accent}" v-tooltip="t('pages.setup.appearance.customAccent')"><i class="bi bi-eyedropper"></i><input type="color" class="sr-only" :value="appearance.accent" @input="appearance.accent = ($event.target as HTMLInputElement).value"></label>
        </span>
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
    </div>
    <p class="text-sm opacity-50"><i class="bi bi-info-circle mr-1"></i>{{ t('pages.setup.appearance.more') }}</p>
  </div>
</template>

<style scoped>
.themes {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(10rem, 1fr));
  gap: 0.75rem;
}

.theme {
  padding: 0.375rem;
  border-radius: calc(0.75 * var(--zyn-br, 1rem));
  border: 1px solid transparent;
  background: var(--zyn-ov-darker-200);
  transition: transform 0.25s cubic-bezier(0.22, 1, 0.36, 1), border-color 0.2s ease, background 0.2s ease;
  animation: theme-in 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: calc(0.05s * var(--index) + 0.15s);
}

.theme:hover {
  transform: translateY(-3px);
  background: var(--zyn-ov-brighter-100);
}

.theme.active {
  border-color: var(--zyn-accent);
  background: var(--zyn-ov-brighter-100);
}

.theme-preview {
  height: 5.5rem;
  border: 1px solid rgba(127, 127, 127, 0.25);
}

.theme-bar {
  height: 0.4rem;
  width: 2.5rem;
  border-radius: 1rem;
}

.theme-bar.short {
  width: 1.25rem;
  opacity: 0.4;
}

.theme-check {
  width: 1.5rem;
  height: 1.5rem;
  border-radius: 50%;
  color: #fff;
  opacity: 0;
  transform: scale(0.4);
  transition: opacity 0.2s ease, transform 0.3s cubic-bezier(0.34, 1.56, 0.64, 1);
}

.theme.active .theme-check {
  opacity: 1;
  transform: scale(1);
}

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

.segmented {
  background: var(--zyn-ov-darker-200);
}

@keyframes theme-in {
  from {
    opacity: 0;
    transform: translateY(1rem) scale(0.96);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}
</style>
