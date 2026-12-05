<script setup lang="ts">
import {computed, nextTick, ref} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import Collapsable from "../desktopelements/Collapsable.vue";
import {ANIMATION_LEVELS, FEATURED_THEMES, ROUNDING_RANGE, SCALE_RANGE, ZyneonSettings, type Theme} from "../../../assets/zyneon/scripts";
import {openTextFile, saveTextFile, type TextFileOptions} from "../../../assets/zyneon/scripts/files.ts";
import LanguageSwitcher from "../desktopelements/LanguageSwitcher.vue";

const { t } = useI18n();

const ACCENT_PRESETS = ["#8400FF", "#2563EB", "#0BE052", "#FFEA00", "#F97316", "#EF4444"];
const DARK_BACKGROUNDS = ["#131316", "#0b0b0d", "#18181b", "#1a1625", "#101820", "#1c1917"];
const LIGHT_BACKGROUNDS = ["#F4F4F5", "#FFFFFF", "#FAF5FF", "#EFF6FF", "#F0FDF4", "#FFF7ED"];
const LIGHT_FOREGROUNDS = ["#FFFFFF", "#E4E4E7", "#A1A1AA", "#E0F2FE", "#ECFDF5", "#FFF7ED"];
const DARK_FOREGROUNDS = ["#18181B", "#27272A", "#52525B", "#1E3A8A", "#14532D", "#7C2D12"];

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

const BACKGROUNDS = computed(() => appearance.light ? LIGHT_BACKGROUNDS : DARK_BACKGROUNDS);
const FOREGROUNDS = computed(() => appearance.light ? DARK_FOREGROUNDS : LIGHT_FOREGROUNDS);

const themes = computed(() => ZyneonSettings.themes);
const activeTheme = computed(() => ZyneonSettings.activeTheme);
// the active theme stays in its place among the other themes as well, so clicking it there doesn't move the grid
const featuredThemes = computed(() => {
  const featured = themes.value.filter(theme => FEATURED_THEMES.includes(theme.id));
  const active = activeTheme.value;
  return active && !featured.includes(active) ? [...featured, active] : featured;
});
const otherThemes = computed(() => themes.value.filter(theme => !FEATURED_THEMES.includes(theme.id)));
const themeName = (theme: Theme) => theme.builtIn ? t(`pages.settings.appearance.themes.builtIn.${theme.id}`) : theme.name;
const themePreview = (theme: Theme) => {
  const glow = theme.values.glow === "accent" ? theme.values.accent : theme.values.glow;
  const strength = Math.round(theme.values.glowStrength * 100);
  return {
    background: `radial-gradient(circle at bottom right, color-mix(in srgb, ${glow} ${strength}%, transparent) 0%, ${theme.values.background} 90%)`,
    color: theme.values.foreground,
    borderRadius: `${0.5 * theme.values.rounding}rem`
  };
};

const addingTheme = ref(false);
const newThemeName = ref("");
const newThemeInput = ref<HTMLInputElement | null>(null);
const startAddingTheme = async () => {
  newThemeName.value = t("pages.settings.appearance.themes.defaultName", {number: ZyneonSettings.customThemes.length + 1});
  addingTheme.value = true;
  await nextTick();
  newThemeInput.value?.select();
};
const saveNewTheme = () => {
  if (newThemeName.value.trim()) ZyneonSettings.saveTheme(newThemeName.value);
  addingTheme.value = false;
};

const themeFileOptions = (title: string): TextFileOptions => ({title, filterName: t("pages.settings.appearance.themes.fileType"), extension: "json"});
const themeMessage = ref<{text: string, error: boolean} | null>(null);
let themeMessageTimer: ReturnType<typeof setTimeout> | undefined;
const showThemeMessage = (text: string, error = false) => {
  themeMessage.value = {text, error};
  clearTimeout(themeMessageTimer);
  themeMessageTimer = setTimeout(() => themeMessage.value = null, 5000);
};
const fileName = (name: string) => (name.replace(/[\\/:*?"<>|]/g, "_").trim() || "theme") + ".json";

const exportThemes = async (list: Theme[], name: string) => {
  try {
    const text = ZyneonSettings.exportThemes(list, themeName);
    if (await saveTextFile(themeFileOptions(t("pages.settings.appearance.themes.export")), fileName(name), text)) {
      showThemeMessage(t("pages.settings.appearance.themes.exported", {count: list.length}));
    }
  } catch (error) {
    showThemeMessage(t("pages.settings.appearance.themes.exportFailed", {error: (error as Error).message}), true);
  }
};

const importThemes = async () => {
  try {
    const file = await openTextFile(themeFileOptions(t("pages.settings.appearance.themes.import")));
    if (!file) return;
    const added = ZyneonSettings.importThemes(file.text);
    showThemeMessage(t("pages.settings.appearance.themes.imported", {count: added.length}));
  } catch (error) {
    showThemeMessage(t("pages.settings.appearance.themes.importFailed", {error: (error as Error).message}), true);
  }
};

const confirmDelete = ref<string | null>(null);
const deleteTheme = (theme: Theme) => {
  if (confirmDelete.value === theme.id) {
    ZyneonSettings.deleteTheme(theme.id);
    confirmDelete.value = null;
  } else {
    confirmDelete.value = theme.id;
  }
};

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
          <i class="icon-paintbrush flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.appearance.themes.title') }}</span>
          <button class="zyn-btn compact transparent" :title="t('pages.settings.appearance.themes.importHint')" @click="importThemes">
            <i class="bi bi-box-arrow-in-down"></i>
            <span>{{ t('pages.settings.appearance.themes.import') }}</span>
          </button>
          <button class="zyn-btn compact transparent" :disabled="ZyneonSettings.customThemes.length === 0" :title="t('pages.settings.appearance.themes.exportAllHint')" @click="exportThemes(ZyneonSettings.customThemes, t('pages.settings.appearance.themes.exportAllFile'))">
            <i class="bi bi-box-arrow-up"></i>
            <span>{{ t('pages.settings.appearance.themes.exportAll') }}</span>
          </button>
        </div>
        <p class="px-2 pt-2">
          {{ t('pages.settings.appearance.themes.description') }}<br>
          <span class="opacity-50 text-sm">{{ t('pages.settings.appearance.themes.hint') }}</span>
        </p>
        <p v-if="themeMessage" class="px-2 text-sm" :class="themeMessage.error ? 'zyn-text-danger' : 'opacity-75'">{{ themeMessage.text }}</p>
        <div class="theme-grid px-2 pt-2 text-sm">
          <div v-for="theme in featuredThemes" :key="theme.id" class="theme" :class="{active: activeTheme?.id === theme.id}" role="button" tabindex="0" :title="themeName(theme)" @click="ZyneonSettings.applyTheme(theme)" @keydown.enter="ZyneonSettings.applyTheme(theme)" @mouseleave="confirmDelete = confirmDelete === theme.id ? null : confirmDelete">
            <div class="preview" :style="themePreview(theme)">
              <span class="dot" :style="{background: theme.values.accent}"></span>
              <span class="sample">Aa</span>
            </div>
            <div class="flex items-center gap-1">
              <span class="grow truncate px-1">{{ themeName(theme) }}</span>
              <button class="delete" :title="t('pages.settings.appearance.themes.export')" @click.stop="exportThemes([theme], themeName(theme))" @keydown.enter.stop>
                <i class="bi bi-download"></i>
              </button>
              <button v-if="!theme.builtIn" class="delete" :class="{confirm: confirmDelete === theme.id}" :title="t(confirmDelete === theme.id ? 'pages.settings.appearance.themes.confirmDelete' : 'pages.settings.appearance.themes.delete')" @click.stop="deleteTheme(theme)" @keydown.enter.stop>
                <i class="bi" :class="confirmDelete === theme.id ? 'bi-check-lg' : 'bi-trash'"></i>
              </button>
            </div>
          </div>
          <div v-if="!addingTheme" class="theme add" role="button" tabindex="0" :title="t('pages.settings.appearance.themes.add')" @click="startAddingTheme" @keydown.enter="startAddingTheme">
            <div class="preview"><i class="bi bi-plus-lg text-xl"></i></div>
            <span class="truncate">{{ t('pages.settings.appearance.themes.add') }}</span>
          </div>
          <div v-else class="theme add editing">
            <div class="preview" :style="activeTheme ? themePreview(activeTheme) : {}"><i class="bi bi-floppy text-xl"></i></div>
            <div class="flex items-center gap-1">
              <input ref="newThemeInput" v-model="newThemeName" class="zyn-input grow min-w-0" maxlength="40" :placeholder="t('pages.settings.appearance.themes.namePlaceholder')" @keydown.enter="saveNewTheme" @keydown.esc="addingTheme = false">
              <button class="delete" :title="t('pages.settings.appearance.themes.save')" @click="saveNewTheme"><i class="bi bi-check-lg"></i></button>
              <button class="delete" :title="t('pages.settings.appearance.themes.cancel')" @click="addingTheme = false"><i class="bi bi-x-lg"></i></button>
            </div>
          </div>
        </div>
        <div v-if="otherThemes.length > 0" class="px-2 pt-3">
          <Collapsable class="zyn-br-md text-sm">
            <template #header>
              <span class="text-base">{{ t('pages.settings.appearance.themes.more', {count: otherThemes.length}) }}</span>
            </template>
            <template #content>
              <div class="theme-grid p-3">
                <div v-for="theme in otherThemes" :key="theme.id" class="theme" :class="{active: activeTheme?.id === theme.id}" role="button" tabindex="0" :title="themeName(theme)" @click="ZyneonSettings.applyTheme(theme)" @keydown.enter="ZyneonSettings.applyTheme(theme)" @mouseleave="confirmDelete = confirmDelete === theme.id ? null : confirmDelete">
                  <div class="preview" :style="themePreview(theme)">
                    <span class="dot" :style="{background: theme.values.accent}"></span>
                    <span class="sample">Aa</span>
                  </div>
                  <div class="flex items-center gap-1">
                    <span class="grow truncate px-1">{{ themeName(theme) }}</span>
                    <button class="delete" :title="t('pages.settings.appearance.themes.export')" @click.stop="exportThemes([theme], themeName(theme))" @keydown.enter.stop>
                      <i class="bi bi-download"></i>
                    </button>
                    <button v-if="!theme.builtIn" class="delete" :class="{confirm: confirmDelete === theme.id}" :title="t(confirmDelete === theme.id ? 'pages.settings.appearance.themes.confirmDelete' : 'pages.settings.appearance.themes.delete')" @click.stop="deleteTheme(theme)" @keydown.enter.stop>
                      <i class="bi" :class="confirmDelete === theme.id ? 'bi-check-lg' : 'bi-trash'"></i>
                    </button>
                  </div>
                </div>
              </div>
            </template>
          </Collapsable>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-palette flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.appearance.colors.title') }}</span>
          <button class="zyn-btn compact transparent" @click="ZyneonSettings.resetAppearance('accent', 'background', 'foreground', 'glow', 'glowStrength', 'light')">
            <i class="bi bi-arrow-counterclockwise"></i>
            <span>{{ t('pages.settings.appearance.reset') }}</span>
          </button>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.appearance.colors.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.colors.light.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.colors.light.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" :checked="appearance.light" @change="ZyneonSettings.setLight(inputChecked($event))">
            </div>
          </div>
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
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.colors.foreground.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.colors.foreground.description") }}</span>
            </p>
            <div class="flex gap-2 py-2">
              <button v-for="color in FOREGROUNDS" :key="color" class="swatch" :class="{active: sameColor(color, appearance.foreground)}" :style="{background: color}" :title="color" @click="appearance.foreground = color"></button>
              <label class="swatch custom" :class="{active: isCustom(appearance.foreground, FOREGROUNDS)}" :style="isCustom(appearance.foreground, FOREGROUNDS) ? {background: appearance.foreground} : {}" :title="t('pages.settings.appearance.colors.custom')">
                <i class="bi bi-eyedropper"></i>
                <input type="color" :value="appearance.foreground" @input="appearance.foreground = inputValue($event)">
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
          <button class="zyn-btn compact transparent" @click="ZyneonSettings.resetAppearance('rounding', 'classicMenu')">
            <i class="bi bi-arrow-counterclockwise"></i>
            <span>{{ t('pages.settings.appearance.reset') }}</span>
          </button>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.appearance.display.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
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
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.display.classicMenu.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.display.classicMenu.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" v-model="appearance.classicMenu">
            </div>
          </div>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-person-gear flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.appearance.personal.title') }}</span>
          <button class="zyn-btn compact transparent" @click="ZyneonSettings.resetAppearance('scale', 'transparency', 'shadows', 'animations')">
            <i class="bi bi-arrow-counterclockwise"></i>
            <span>{{ t('pages.settings.appearance.reset') }}</span>
          </button>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.appearance.personal.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex justify-between border-b py-2">
            <p>
              <span class="text-base">{{ t('pages.start.setup.language.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.start.setup.language.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <LanguageSwitcher/>
            </div>
          </div>
          <div class="flex justify-between border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.display.scale.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.display.scale.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="range" class="zyn-range w-40" :min="SCALE_RANGE.min * 100" :max="SCALE_RANGE.max * 100" step="5" :value="Math.round((scaleDraft ?? appearance.scale) * 100)" @input="scaleDraft = Number(inputValue($event)) / 100" @change="commitScale">
              <label class="value">
                <input type="number" :min="SCALE_RANGE.min * 100" :max="SCALE_RANGE.max * 100" step="1" :value="Math.round((scaleDraft ?? appearance.scale) * 100)" @change="commitTyped($event, SCALE_RANGE.min * 100, SCALE_RANGE.max * 100, value => appearance.scale = value, appearance.scale)" @keydown.enter="($event.target as HTMLInputElement).blur()">%
              </label>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.personal.transparency.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.personal.transparency.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" v-model="appearance.transparency">
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.personal.shadows.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.personal.shadows.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" v-model="appearance.shadows">
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row gap-2 py-2" :class="{'border-b': canChangeFrame}">
            <p>
              <span class="text-base">{{ t("pages.settings.appearance.personal.animations.title") }}</span><br>
              <span class="opacity-50">{{ t("pages.settings.appearance.personal.animations.description") }}</span>
            </p>
            <div class="flex items-center justify-center">
              <div class="zyn-segmented">
                <button v-for="level in ANIMATION_LEVELS" :key="level" type="button" :class="{'active': appearance.animations === level}" @click="appearance.animations = level">{{ t('pages.settings.appearance.personal.animations.' + level) }}</button>
              </div>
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
  </div>
</template>

<style scoped>
.theme-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(8.5rem, 1fr));
  gap: 0.75rem;
}

.theme {
  display: flex;
  flex-direction: column;
  gap: 0.4rem;
  padding: 0.4rem;
  border-radius: var(--zyn-br-md);
  outline: 2px solid transparent;
  cursor: pointer;
  transition: background 0.15s ease, outline-color 0.15s ease;
}

.theme:hover, .theme:focus-visible {
  background: var(--zyn-ov-brighter-100);
}

.theme.active {
  outline-color: var(--zyn-foreground-alt);
}

.theme .preview {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  height: 4rem;
  border-radius: var(--zyn-br-sm);
  box-shadow: inset 0 0 0 1px var(--zyn-ov-brighter-300);
  overflow: hidden;
}

.theme .dot {
  position: absolute;
  top: 0.5rem;
  left: 0.5rem;
  width: 0.8rem;
  height: 0.8rem;
  border-radius: 999px;
}

.theme .sample {
  font-size: 1.25rem;
  font-weight: 700;
}

.theme.add .preview {
  border: 1px dashed var(--zyn-ov-brighter-400);
  box-shadow: none;
  opacity: 0.75;
}

.theme.editing {
  cursor: default;
}

.theme .delete {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 1.5rem;
  height: 1.5rem;
  flex-shrink: 0;
  border-radius: var(--zyn-br-xs);
  opacity: 0.6;
  cursor: pointer;
}

.theme .delete:hover {
  opacity: 1;
  background: var(--zyn-ov-brighter-200);
}

.theme .delete.confirm {
  opacity: 1;
  color: var(--zyn-fg-danger-alt);
  background: var(--zyn-danger);
}

.swatch {
  position: relative;
  width: 1.9rem;
  height: 1.9rem;
  border-radius: 999px;
  cursor: pointer;
  outline: 2px solid transparent;
  outline-offset: 2px;
  box-shadow: inset 0 0 0 1px var(--zyn-ov-brighter-300);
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
