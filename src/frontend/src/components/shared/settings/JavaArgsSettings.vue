<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {useInstanceSettings, type InstanceField} from "../../../assets/zyneon/scripts/instances";
import SettingResetButton from "./SettingResetButton.vue";
import {getApiStatus} from "../../../assets/zyneon/scripts/shared";

const props = withDefaults(
    defineProps<{
      instance?: string
    }>(),
    {
      instance: undefined
    }
)

const {t} = useI18n();
const settings = useInstanceSettings(() => props.instance);

const MIN_MEMORY = 512;
const STEP_MEMORY = 512;
const FALLBACK_MAX_MEMORY = 32768;

const maxMemory = computed<number>(() => {
  const total = getApiStatus().system.memory?.totalMb ?? 0;
  if (total < 2 * STEP_MEMORY) {
    return FALLBACK_MAX_MEMORY;
  }
  return Math.floor(total / STEP_MEMORY) * STEP_MEMORY;
});
const MEMORY_UNIT_KEY = "nex.memoryUnit";
const SNAP_POINTS = [2048, 4096, 8192, 12288, 16384];
const SLIDER_MIN = 1024;
const MB_PER_GB = 1024;
const SNAP_RANGE_FRACTION = 0.025;

type MemoryUnit = "mb" | "gb";

function readUnit(): MemoryUnit {
  try {
    return localStorage.getItem(MEMORY_UNIT_KEY) === "gb" ? "gb" : "mb";
  } catch {
    return "mb";
  }
}

const memory = ref(4096);
const unit = ref<MemoryUnit>(readUnit());

const snapPoints = computed<number[]>(() => {
  return SNAP_POINTS.filter((point: number) => point > SLIDER_MIN && point < maxMemory.value);
});

const shownMemory = computed<number>(() => {
  return unit.value === "gb" ? memory.value / MB_PER_GB : memory.value;
});

const unitLabel = computed<string>(() => {
  return unit.value === "gb" ? t('pages.settings.java.arguments.memory.unitGb') : t('pages.settings.java.arguments.memory.unit');
});

function toggleUnit() {
  unit.value = unit.value === "gb" ? "mb" : "gb";
  try {
    localStorage.setItem(MEMORY_UNIT_KEY, unit.value);
  } catch {
    return;
  }
}

function tickStyle(point: number): Record<string, string> {
  const fraction = (point - SLIDER_MIN) / (maxMemory.value - SLIDER_MIN);
  return {left: `calc(0.45rem + (100% - 0.9rem) * ${fraction})`};
}

function formatMemory(value: number): string {
  if (unit.value === "gb") {
    return `${value / MB_PER_GB} ${t('pages.settings.java.arguments.memory.unitGb')}`;
  }
  return `${value} ${t('pages.settings.java.arguments.memory.unit')}`;
}

function selectPoint(point: number) {
  void commitMemory(point);
}

function snap(value: number): number {
  const range = Math.max(SNAP_RANGE_FRACTION * (maxMemory.value - SLIDER_MIN), STEP_MEMORY / 2);
  for (const point of snapPoints.value) {
    if (Math.abs(value - point) <= range) {
      return point;
    }
  }
  return value;
}

const saveState: {busy: boolean; queued: number | null} = {busy: false, queued: null};

async function commitMemory(value: number) {
  memory.value = value;
  if (saveState.busy) {
    saveState.queued = value;
    return;
  }
  saveState.busy = true;
  let next: number | null = value;
  while (next !== null) {
    saveState.queued = null;
    await settings.save("memory", next);
    next = saveState.queued;
  }
  saveState.busy = false;
}

watch(() => settings.value("memory"), value => {
  if (value !== undefined && !saveState.busy) {
    memory.value = value;
  }
}, {immediate: true});

function showSlider(event: Event) {
  const input = event.target as HTMLInputElement;
  const snapped = snap(Number(input.value));
  input.value = String(snapped);
  memory.value = snapped;
}

function saveMemory(event: Event) {
  const input = event.target as HTMLInputElement;
  const typed = Number(input.value);
  const value = input.type === "number" && unit.value === "gb" ? Math.round(typed * MB_PER_GB) : typed;
  if (input.value.trim() === "" || !Number.isInteger(value) || value < MIN_MEMORY) {
    memory.value = settings.value("memory") ?? 4096;
    input.value = String(input.type === "number" ? shownMemory.value : memory.value);
    return;
  }
  const clamped = Math.min(value, maxMemory.value);
  void commitMemory(clamped);
  input.value = String(input.type === "number" ? shownMemory.value : clamped);
}

function saveText(field: InstanceField, event: Event) {
  const text = (event.target as HTMLTextAreaElement).value.trim();
  void settings.save(field, text);
}
</script>

<template>
  <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col gap-2 p-4">
      <div class="flex gap-4 items-center">
        <i class="bi bi-terminal flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
        <span class="font-bold grow">{{ t('pages.settings.java.arguments.title') }}</span>
      </div>
      <p class="px-2 pt-2">
        {{ t('pages.settings.java.arguments.description') }}
      </p>
      <div class="flex flex-col px-2 text-sm">
        <div class="flex flex-col lg:justify-between lg:items-center gap-2 border-b lg:flex-row py-2">
          <p class="min-w-0">
            <span class="text-base">{{ t('pages.settings.java.arguments.memory.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.java.arguments.memory.description') }}</span>
          </p>
          <div class="flex items-center justify-center gap-3 shrink-0">
            <SettingResetButton :visible="settings.overridden('memory')" @reset="settings.reset('memory')"/>
            <div class="memory-slider">
              <input type="range" class="zyn-range w-full" :min="SLIDER_MIN" :max="maxMemory" step="512"
                     :value="memory" :disabled="!settings.data.value"
                     @input="showSlider" @change="saveMemory">
              <button v-for="point in snapPoints" :key="point" type="button" class="memory-tick"
                      :class="{active: memory === point}" :style="tickStyle(point)"
                      :disabled="!settings.data.value" :aria-label="formatMemory(point)"
                      :data-label="formatMemory(point)" @click="selectPoint(point)"></button>
            </div>
            <label class="value memory-value">
              <input type="number" :min="unit === 'gb' ? 0.5 : 512" :max="unit === 'gb' ? maxMemory / 1024 : maxMemory"
                     :step="unit === 'gb' ? 0.5 : 512" placeholder="4096"
                     class="memory-input" :value="shownMemory" :disabled="!settings.data.value"
                     @change="saveMemory"/>
              <button type="button" class="memory-unit" @click.prevent="toggleUnit">
                {{ unitLabel }}<i class="bi bi-arrow-left-right memory-unit-icon"></i>
              </button>
            </label>
          </div>
        </div>
        <div class="flex flex-col lg:justify-between border-b py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.java.arguments.jvmArgs.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.java.arguments.jvmArgs.description') }}</span>
          </p>
          <div class="flex items-center justify-center gap-2">
            <textarea class="zyn-input zyn-textarea w-full mt-2 mb-1 compact shadowless" rows="2" maxlength="2048" spellcheck="false"
                      :value="settings.value('jvmArguments') ?? ''" :disabled="!settings.data.value"
                      @change="saveText('jvmArguments', $event)"></textarea>
            <SettingResetButton :visible="settings.overridden('jvmArguments')" @reset="settings.reset('jvmArguments')"/>
          </div>
        </div>
        <div class="flex flex-col lg:justify-between py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.java.arguments.envArgs.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.java.arguments.envArgs.description') }}</span>
          </p>
          <div class="flex items-center justify-center gap-2">
            <textarea class="zyn-input zyn-textarea w-full mt-2 compact shadowless" rows="2" maxlength="2048" spellcheck="false"
                      :value="settings.value('environmentArguments') ?? ''" :disabled="!settings.data.value"
                      @change="saveText('environmentArguments', $event)"></textarea>
            <SettingResetButton :visible="settings.overridden('environmentArguments')" @reset="settings.reset('environmentArguments')"/>
          </div>
        </div>
      </div>
      <p v-if="settings.failed.value" class="px-2 text-sm zyn-text-danger-alt" role="alert">
        {{ t('pages.settings.instance.error') }}
      </p>
    </div>
  </Card>
</template>

<style scoped>
label.memory-value.value {
  width: auto;
  gap: 0.25rem;
  white-space: nowrap;
}

.memory-slider {
  position: relative;
  width: 10rem;
}

.memory-tick {
  position: absolute;
  top: 100%;
  width: 1rem;
  height: 0.9rem;
  margin-left: -0.5rem;
  padding: 0;
  border: none;
  background: transparent;
  cursor: pointer;
}

.memory-tick::before {
  content: "";
  position: absolute;
  top: 0;
  left: calc(50% - 1px);
  width: 2px;
  height: 0.3rem;
  border-radius: 1px;
  background: var(--zyn-ov-brighter-300);
  transition: background 0.15s ease, height 0.15s ease;
}

.memory-tick:hover::before,
.memory-tick:focus-visible::before {
  height: 0.5rem;
  background: var(--zyn-accent-alt);
}

.memory-tick.active::before {
  height: 0.45rem;
  background: var(--zyn-accent-alt);
}

.memory-tick::after {
  content: attr(data-label);
  position: absolute;
  bottom: calc(100% + 1.4rem);
  left: 50%;
  padding: 0.2rem 0.5rem;
  border-radius: 0.375rem;
  background: var(--zyn-ov-darker-600);
  color: white;
  font-size: 0.75rem;
  white-space: nowrap;
  opacity: 0;
  pointer-events: none;
  transform: translateX(-50%);
  transition: opacity 0.15s ease;
}

.memory-tick:hover::after,
.memory-tick:focus-visible::after {
  opacity: 1;
}

.memory-unit {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  padding: 0 0.25rem;
  border-radius: 0.25rem;
  cursor: pointer;
  opacity: 0.85;
  transition: background 0.15s ease;
}

.memory-unit-icon {
  font-size: 0.65rem;
  opacity: 0.6;
}

.memory-unit:hover .memory-unit-icon {
  opacity: 1;
}

.memory-unit:hover {
  background: var(--zyn-ov-brighter-200);
}

.memory-input {
  width: 6ch;
  text-align: left;
}
</style>
