<script setup lang="ts">
import LanguageSwitcher from "../desktopelements/LanguageSwitcher.vue";
import Card from "../desktopelements/Card.vue";
import {useI18n} from "vue-i18n";
import {getApiStatus} from "../../../assets/zyneon/scripts";
import AccountPrivacySettings from "./AccountPrivacySettings.vue";
import {onMounted, ref} from "vue";
import DownloadSettingsCard from "../desktopelements/DownloadSettingsCard.vue";
import AppOnInstanceSettings from "./AppOnInstanceSettings.vue";
const { t } = useI18n();

const bridge = window as unknown as {
  discordRpcStatus?: () => Promise<unknown>;
  setDiscordRpc?: (enabled: boolean) => Promise<unknown>;
};
const discordAvailable = ref(false);
const discordEnabled = ref(false);
onMounted(async () => {
  if (typeof bridge.discordRpcStatus !== "function") return;
  try {
    const status = await bridge.discordRpcStatus() as {available?: boolean, enabled?: boolean} | null;
    discordAvailable.value = status?.available === true;
    discordEnabled.value = status?.enabled === true;
  } catch {
    discordAvailable.value = false;
  }
});
const setDiscordEnabled = (enabled: boolean) => {
  discordEnabled.value = enabled;
  void bridge.setDiscordRpc?.(enabled);
};
const isApp = getApiStatus().version.build !== "web-static";

const landingPage = ref(localStorage?.getItem("nexapp.neo.settings.general.startpage") ?? "/dashboard");
const setLandingPage = (page:string) => {
  if(page) {
    localStorage.setItem("nexapp.neo.settings.general.startpage",page)
    landingPage.value = page;
  }
}

</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-cuboid flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.general.basics.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.general.basics.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex justify-between py-2">
            <p>
              <span class="text-base">{{ t('pages.start.setup.language.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.start.setup.language.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <LanguageSwitcher/>
            </div>
          </div>
          <div v-if="isApp" class="flex justify-between border-t py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.general.basics.landingPage.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.general.basics.landingPage.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <select class="zyn-select" :value="landingPage" @change="setLandingPage(($event.target as HTMLSelectElement).value)">
                <option v-if="isApp" value="/dashboard">{{ t('menu.dashboard') }}</option>
                <option v-else value="/dashboard">{{ t('menu.start') }}</option>
                <option v-if="isApp" value="/discover">{{ t('menu.discover') }}</option>
                <option v-if="isApp" value="/library">{{ t('menu.library') }}</option>
                <option value="/skins">{{ t('menu.skins') }}</option>
              </select>
            </div>
          </div>
        </div>
      </div>
    </Card>
    <Card v-if="!isApp">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-rocket-takeoff flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.general.install.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.general.install.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex justify-end py-2">
            <div class="flex items-center justify-center">
              <router-link to="/download" class="zyn-btn compact accent">
                <i class="bi bi-download"></i>
                {{ t('menu.download') }}
              </router-link>
            </div>
          </div>
        </div>
      </div>
    </Card>
    <AppOnInstanceSettings v-if="isApp"/>
    <Card v-if="isApp" border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-shield-lock flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.general.privacy.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.general.privacy.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.general.privacy.discordRPC.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.general.privacy.discordRPC.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" :checked="discordEnabled" :disabled="!discordAvailable" @change="setDiscordEnabled(($event.target as HTMLInputElement).checked)">
            </div>
          </div>
          <AccountPrivacySettings class="border-t"/>
        </div>
      </div>
    </Card>
    <DownloadSettingsCard v-if="isApp"/>
  </div>
</template>