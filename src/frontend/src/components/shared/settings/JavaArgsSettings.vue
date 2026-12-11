<script setup lang="ts">
import {ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {useInstanceSettings, type InstanceField} from "../../../assets/zyneon/scripts/instances";
import SettingResetButton from "./SettingResetButton.vue";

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
const memory = ref(4096);

watch(() => settings.value("memory"), value => {
  if (value !== undefined) {
    memory.value = value;
  }
}, {immediate: true});

function showSlider(event: Event) {
  memory.value = Number((event.target as HTMLInputElement).value);
}

function saveMemory(event: Event) {
  const input = event.target as HTMLInputElement;
  const value = Number(input.value);
  if (!Number.isInteger(value) || value < MIN_MEMORY) {
    memory.value = settings.value("memory") ?? 4096;
    input.value = String(memory.value);
    return;
  }
  memory.value = value;
  void settings.save("memory", value);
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
        <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.java.arguments.memory.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.java.arguments.memory.description') }}</span>
          </p>
          <div class="flex items-center justify-center gap-5">
            <SettingResetButton :visible="settings.overridden('memory')" @reset="settings.reset('memory')"/>
            <input type="range" class="zyn-range w-40" min="1024" max="32768" step="512"
                   :value="memory" :disabled="!settings.data.value"
                   @input="showSlider" @change="saveMemory">
            <label class="value">
              <input type="number" min="512" step="512" placeholder="4096"
                     class="memory-input" :value="memory" :disabled="!settings.data.value"
                     @change="saveMemory"/>{{ t('pages.settings.java.arguments.memory.unit') }}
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
.memory-input {
  min-width: 3.5rem;
  max-width: 4.5rem;
}
</style>
