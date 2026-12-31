<script setup lang="ts">
import {ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {downloadDisplay, saveDownloadSettings, unitFactor, useDownloads, type DownloadDisplay, type SpeedUnit} from "../../../assets/zyneon/scripts/downloads";
import Card from "../desktopelements/Card.vue";

const {t} = useI18n();
const {state, unavailable} = useDownloads();
const unit = ref<SpeedUnit>("MB");
const speed = ref<number | string>(0);
const saving = ref(false);
const failed = ref(false);

/**
 * @param limit    the limit in bytes per second, `0` for none
 * @param nextUnit the unit it is shown in
 * @returns the value of the limit field, empty for no limit
 */
function shownLimit(limit: number, nextUnit: SpeedUnit): number | string {
  return limit === 0 ? "" : limit / unitFactor(nextUnit);
}

function syncPreferences() {
  const preferences = state.value?.preferences;
  if (!preferences) return;
  unit.value = preferences.unit;
  speed.value = shownLimit(preferences.limitBytesPerSecond, preferences.unit);
}

watch([() => state.value?.preferences.unit, () => state.value?.preferences.limitBytesPerSecond],
    syncPreferences, {immediate: true});

async function applySettings(nextUnit: SpeedUnit, limit: number) {
  const current = state.value?.preferences;
  if (!current || saving.value) return;
  unit.value = nextUnit;
  speed.value = shownLimit(limit, nextUnit);
  failed.value = false;
  if (current.unit === nextUnit && current.limitBytesPerSecond === limit) return;
  saving.value = true;
  try {
    await saveDownloadSettings(nextUnit, limit);
  } catch {
    failed.value = true;
    syncPreferences();
  } finally {
    saving.value = false;
  }
}

function switchUnit(event: Event) {
  const preferences = state.value?.preferences;
  if (!preferences) return;
  const nextUnit = (event.target as HTMLSelectElement).value as SpeedUnit;
  void applySettings(nextUnit, preferences.limitBytesPerSecond);
}

/** The switches for what the download page shows, in their order. */
const DISPLAY_SWITCHES: (keyof DownloadDisplay)[] = ["showElapsed", "showRemaining", "limitWarning"];

function changeLimit(event: Event) {
  const input = event.target as HTMLInputElement;
  if (!input.reportValidity()) {
    syncPreferences();
    return;
  }
  const value = input.value === "" ? 0 : input.valueAsNumber;
  let bytes = 0;
  if (value !== 0) {
    bytes = Math.max(1, Math.round(value * unitFactor(unit.value)));
  }
  void applySettings(unit.value, bytes);
}
</script>

<template>
  <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col gap-2 p-4 settings">
      <div class="flex gap-4 items-center">
        <i class="icon-download flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
        <span class="font-bold grow">{{ t('pages.settings.downloads.title') }}</span>
      </div>
      <p class="px-2 pt-2">{{ t('pages.settings.downloads.description') }}</p>
      <div class="flex flex-col px-2 text-sm">
        <div class="flex justify-between border-b py-2">
          <p>
            <span id="download-unit-label" class="text-base">{{ t('pages.settings.downloads.unit.title') }}</span><br>
            <span id="download-unit-help" class="opacity-50">{{ t('pages.settings.downloads.unit.description') }}</span>
          </p>
          <div class="flex items-center justify-center">
            <select class="zyn-select" :value="unit" :disabled="saving || !state" @change="switchUnit"
                    aria-labelledby="download-unit-label" aria-describedby="download-unit-help">
              <option value="MB">MB/s</option>
              <option value="Mbit">Mbit/s</option>
            </select>
          </div>
        </div>
        <div class="flex justify-between border-b py-2">
          <p>
            <span id="download-limit-label" class="text-base">{{ t('pages.settings.downloads.limit.title', {unit: unit + '/s'}) }}</span><br>
            <span id="download-limit-help" class="opacity-50">{{ t('pages.settings.downloads.limit.description') }}</span>
          </p>
          <div class="flex items-center justify-center">
            <input class="zyn-input compact shadowless w-18" type="number" min="0" step="any" placeholder="∞"
                   :max="1e12 / unitFactor(unit)" :disabled="saving || !state" v-model="speed" @change="changeLimit"
                   aria-labelledby="download-limit-label" aria-describedby="download-limit-help"/>
          </div>
        </div>
        <div v-for="(key, index) in DISPLAY_SWITCHES" :key="key" class="flex justify-between py-2" :class="{'border-b': index < DISPLAY_SWITCHES.length - 1}">
          <p>
            <span class="text-base">{{ t('pages.settings.downloads.' + key + '.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.downloads.' + key + '.description') }}</span>
          </p>
          <div class="flex items-center justify-center">
            <input type="checkbox" class="zyn-switch" v-model="downloadDisplay[key]" :aria-label="t('pages.settings.downloads.' + key + '.title')">
          </div>
        </div>
      </div>
      <p v-if="failed || unavailable" class="px-2 text-sm zyn-text-danger-alt" role="alert">{{ t('pages.settings.downloads.error') }}</p>
    </div>
  </Card>
</template>