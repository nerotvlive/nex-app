<script setup lang="ts">
import DesktopTitlebar from "../components/shared/DesktopTitlebar.vue";
import ContextMenuHost from "../components/shared/desktopelements/ContextMenuHost.vue";
import TooltipHost from "../components/shared/desktopelements/TooltipHost.vue";
import DebugOverlay from "../components/shared/desktopelements/DebugOverlay.vue";
import {computed, onMounted} from 'vue'
import {WindowControls, ZyneonSettings} from "../assets/zyneon/scripts";
import {useDiscordReporting} from "../assets/zyneon/scripts/discord";
import {useI18n} from "vue-i18n";
import {useRoute} from "vue-router";

const route = useRoute();
const { t } = useI18n();

useDiscordReporting(false);

const withNavigation = computed(() => {
  return (route.path !== '/skineditor' && route.path !== '/intro');
});

const withTitlebar = computed(() => {
  return withNavigation.value && ZyneonSettings.showTitlebar;
});

onMounted(() => {
  ZyneonSettings.setSecondaryFrame(true);
})

const back = () => {
  WindowControls.openMain();
  WindowControls.close();
}
</script>

<template>
  <div class="zyneon-desktop zyn-background-body" id="main">
    <DesktopTitlebar class="zyneon-desktop-titlebar" id="titlebar" :class="withTitlebar ? '' : 'hidden'">
      <template #start>
        <span class="p-3 zyn-foreground-alt">NEX App</span>
      </template>
      <template #title>
        <div/>
      </template>
      <template #additional-buttons>
        <button type="button" style="padding: 0 0.75rem 0 0.7rem;" @click="back" id="titlebar-replay-intro"><i class="bi bi-caret-left-fill mr-1"></i> {{ t('titlebar.back') }}</button>
      </template>
    </DesktopTitlebar>
    <div class="w-full h-full overflow-hidden overflow-y-auto">
      <router-view />
    </div>
    <ContextMenuHost/>
    <TooltipHost/>
    <DebugOverlay/>
  </div>
</template>

<style scoped>
body {
  .zyneon-desktop-titlebar {
    background: var(--zyn-ov-darker-500);

    .titlebar-back-button {
      height: 2.5rem;
      padding: 0 1rem;
    }

    .titlebar-back-button:hover {
      background: var(--zyn-background-brighter);
    }
  }

  .zyneon-desktop {
    position: absolute;
    display: flex;
    flex-direction: column;
    width: 100%;
    height: 100%;
  }
}

body.classic-menu {
  .zyneon-desktop-titlebar {
    background: black;
  }

  .zyneon-desktop {
    background: var(--zyn-background-app) !important;
  }
}
</style>
