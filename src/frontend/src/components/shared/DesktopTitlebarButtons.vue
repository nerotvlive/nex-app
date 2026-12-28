<script setup lang="ts">
import '../../assets/zyneon/css/components/desktop-titlebar-buttons.css';
import { WindowControls } from "../../assets/zyneon/scripts/windowControls.ts"
import {getApiStatus, isApp, ZyneonSettings} from "../../assets/zyneon/scripts";
import {useSlots} from "vue";
import {useI18n} from "vue-i18n";

const {t} = useI18n();
const slots = useSlots();
const hasAdditionalButtons: boolean = !!slots["additional-buttons"];

/**
 * `true` while the app measures itself: minimizing would pause the drawing and maximizing would change the layout of
 * what is measured. Closing stays possible, it ends the measurement.
 */
const locked = () => !!getApiStatus().measure;

const props = withDefaults(
    defineProps<{
      /** Meant to hide the window instead of closing it, currently without effect. */
      hideInsteadClose?: boolean
    }>(),
    {
      hideInsteadClose: false
    }
)
</script>

<template>
  <div class="titlebar-buttons w-fit h-full shrink-0" id="titlebar-buttons" :class="ZyneonSettings.isBorderless || hasAdditionalButtons ? 'flex' : 'hidden'" v-if="isApp">
    <slot name="additional-buttons"></slot>
    <button v-if="ZyneonSettings.isBorderless" type="button" @click="WindowControls.minimize()" id="titlebar-button-minimize" :disabled="locked()" v-tooltip="locked() ? t('measurement.locked') : t('titlebar.minimize')"><i class="icon-minus"></i></button>
    <button v-if="ZyneonSettings.isBorderless" type="button" @click="WindowControls.toggleMaximize()" class="smaller" id="titlebar-button-maximize" :disabled="locked()" v-tooltip="locked() ? t('measurement.locked') : t('titlebar.maximize')"><i class="icon-square"></i></button>
    <button v-if="ZyneonSettings.isBorderless" type="button" @click="WindowControls.close()" class="red" id="titlebar-button-close" v-tooltip="t('titlebar.close')"><i class="icon-x"></i></button>
  </div>
</template>

<style scoped>
  button {
    border: none;
  }
</style>