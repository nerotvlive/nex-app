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

const { t } = useI18n();
const visible = isOfficialWebOrigin() && !isAppWindowWithOnlineUi();
const localAppEnabled = isLocalAppEnabled();
const localAppConnected = isLocalAppConnected();

const toggleLocalApp = () => {
  setLocalAppEnabled(!localAppEnabled);
  window.location.reload();
};
</script>

<template>
  <Card border-override="none" background-override="var(--zyn-ov-brighter-100)" v-if="visible">
    <div class="flex flex-col gap-2 p-4">
      <div class="flex gap-4 items-center">
        <i class="bi bi-pc-display flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
        <span class="font-bold">{{ t("pages.settings.about.localApp.title") }}</span>
      </div>
      <div class="p-2 flex flex-col gap-2">
        <p>{{ t("pages.settings.about.localApp.description") }}</p>
        <p v-if="localAppConnected" class="text-sm opacity-75"><i class="bi bi-check-circle"></i> {{ t("pages.settings.about.localApp.connected") }}</p>
        <p v-else-if="localAppEnabled" class="text-sm opacity-75"><i class="bi bi-exclamation-circle"></i> {{ t("pages.settings.about.localApp.notFound") }}</p>
        <div>
          <button class="zyn-btn compact" @click="toggleLocalApp">
            <i class="bi" :class="localAppEnabled ? 'bi-plug' : 'bi-plug-fill'"></i>
            {{ localAppEnabled ? t("pages.settings.about.localApp.disconnect") : t("pages.settings.about.localApp.connect") }}
          </button>
        </div>
      </div>
    </div>
  </Card>
</template>

<style scoped>

</style>