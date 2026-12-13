<script setup lang="ts">
import {useI18n} from "vue-i18n";

defineProps<{
  /** Shows the button, for example only while an instance overrides the default. */
  visible: boolean
}>();

const emit = defineEmits<{
  reset: [];
}>();

const {t} = useI18n();
</script>

<template>
  <button v-if="visible" type="button" class="zyn-btn compact transparent"
          v-tooltip="t('pages.settings.instance.reset')"
          :aria-label="t('pages.settings.instance.reset')"
          @click="emit('reset')">
    <i class="bi bi-arrow-counterclockwise"></i>
  </button>
</template>
