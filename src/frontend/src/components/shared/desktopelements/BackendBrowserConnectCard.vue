<script setup lang="ts">
import Card from "./Card.vue";
import {
  isAppWindowWithOnlineUi,
  isLocalAppConnected,
  isLocalAppEnabled,
  isOfficialWebOrigin,
  setLocalAppEnabled
} from "../../../assets/zyneon/scripts";
import {useI18n} from "vue-i18n";
import {ref} from "vue";

const props = withDefaults(defineProps<{
  /** Shows a button to hide the card, only while the local app is not enabled or connected. */
  closable?: boolean
  /** A CSS border for the card. */
  borderOverride?: string
  /** A CSS background for the card. */
  backgroundOverride?: string
}>(), {
  closable: false,
  borderOverride: "none",
  backgroundOverride: "var(--zyn-ov-brighter-100)"
});

const closed = ref(false);

const { t } = useI18n();
const visible = isOfficialWebOrigin() && !isAppWindowWithOnlineUi();
const localAppEnabled = isLocalAppEnabled();
const localAppConnected = isLocalAppConnected();
const closable_ = ref(props.closable && !localAppEnabled && !localAppConnected);

const toggleLocalApp = () => {
  setLocalAppEnabled(!localAppEnabled);
  window.location.reload();
};
</script>

<template>
  <Card :borderOverride="borderOverride" :backgroundOverride="backgroundOverride" v-if="visible && !closed">
    <div class="flex flex-col gap-2 p-4">
      <div class="flex gap-4 justify-between items-center">
        <span class="flex gap-4 items-center">
          <i class="bi bi-pc-display flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t("pages.settings.about.localApp.title") }}</span>
        </span>
        <button v-if="closable_" class="zyn-btn darker compact" @click="closed = true">
          <i class="bi bi-x-lg"></i>
        </button>
      </div>
      <div class="p-2 flex flex-col gap-2">
        <p>{{ t("pages.settings.about.localApp.description") }}</p>
        <p v-if="localAppConnected" class="text-sm opacity-75"><i class="bi bi-check-circle"></i> {{ t("pages.settings.about.localApp.connected") }}</p>
        <p v-else-if="localAppEnabled" class="text-sm opacity-75 zyn-text-danger-alt"><i class="bi bi-exclamation-circle"></i> {{ t("pages.settings.about.localApp.notFound") }}</p>
        <div class="flex gap-2 pt-2">
          <button class="zyn-btn compact" @click="toggleLocalApp">
            <i class="bi" :class="localAppEnabled ? 'bi-plug' : 'bi-plug-fill'"></i>
            {{ localAppEnabled ? t("pages.settings.about.localApp.disconnect") : t("pages.settings.about.localApp.connect") }}
          </button>
          <button class="zyn-btn compact accent" @click="closed = true" v-if="localAppEnabled && !localAppConnected">
            <i class="bi bi-download"></i>
            <span>{{ t("menu.download") }}</span>
          </button>
        </div>
      </div>
    </div>
  </Card>
</template>

<style scoped>

</style>