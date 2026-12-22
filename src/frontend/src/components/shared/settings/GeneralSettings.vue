<script setup lang="ts">
import LanguageSwitcher from "../desktopelements/LanguageSwitcher.vue";
import Card from "../desktopelements/Card.vue";
import {useI18n} from "vue-i18n";
import AccountPrivacySettings from "./AccountPrivacySettings.vue";
import {onMounted, ref} from "vue";
import DownloadSettingsCard from "../desktopelements/DownloadSettingsCard.vue";
import AppOnInstanceSettings from "./AppOnInstanceSettings.vue";
import {isApp} from "../../../assets/zyneon/scripts";
import {START_LAST_PAGE, START_NEW_TAB, START_PAGE_KEY} from "../../../assets/zyneon/scripts/tabs";
import {discordStatus, setDiscordEnabled, setDiscordOptions, type DiscordOptions, type DiscordStatus} from "../../../assets/zyneon/scripts/discord";
const { t } = useI18n();

/** Whether Discord Rich Presence is available, switched on and what it shares. */
const discord = ref<DiscordStatus>({available: false, enabled: false, options: null});

/** The options of the presence, in the order of the settings. */
const DISCORD_OPTIONS: readonly (keyof DiscordOptions)[] = ["showPage", "showGame", "showTime"];

onMounted(async () => {
  try {
    discord.value = await discordStatus();
  } catch {
    discord.value = {available: false, enabled: false, options: null};
  }
});

/**
 * @param enabled `true` to show the activity in Discord
 */
const changeDiscordEnabled = async (enabled: boolean) => {
  discord.value = {...discord.value, enabled};
  discord.value = await setDiscordEnabled(enabled).catch(() => discord.value);
};

/**
 * @param option  an option of the presence
 * @param enabled `true` to share it
 */
const changeDiscordOption = async (option: keyof DiscordOptions, enabled: boolean) => {
  if (discord.value.options) discord.value = {...discord.value, options: {...discord.value.options, [option]: enabled}};
  discord.value = await setDiscordOptions({[option]: enabled}).catch(() => discord.value);
};


const landingPage = ref(localStorage?.getItem("nexapp.neo.settings.general.startpage") ?? "/dashboard");
const setLandingPage = (page:string) => {
  if(page) {
    localStorage.setItem("nexapp.neo.settings.general.startpage",page)
    landingPage.value = page;
  }
}

/** The page the app starts with: a page, the last page or the page of new tabs. */
const startPage = ref(localStorage.getItem(START_PAGE_KEY) ?? START_NEW_TAB);

/**
 * @param page the choice, see {@link START_PAGE_KEY}
 */
const setStartPage = (page: string) => {
  if (!page) return;
  localStorage.setItem(START_PAGE_KEY, page);
  startPage.value = page;
};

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
          <div v-if="isApp" class="flex justify-between border-t py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.general.basics.startPage.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.general.basics.startPage.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <select class="zyn-select" :value="startPage" @change="setStartPage(($event.target as HTMLSelectElement).value)">
                <option :value="START_NEW_TAB">{{ t('pages.settings.general.basics.startPage.newTab') }}</option>
                <option :value="START_LAST_PAGE">{{ t('pages.settings.general.basics.startPage.last') }}</option>
                <option value="/dashboard">{{ t('menu.dashboard') }}</option>
                <option value="/discover">{{ t('menu.discover') }}</option>
                <option value="/library">{{ t('menu.library') }}</option>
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
              <input type="checkbox" class="zyn-switch" :checked="discord.enabled" :disabled="!discord.available" @change="changeDiscordEnabled(($event.target as HTMLInputElement).checked)">
            </div>
          </div>
          <div v-for="option in (discord.available && discord.enabled && discord.options ? DISCORD_OPTIONS : [])" :key="option" class="flex flex-col lg:justify-between lg:flex-row border-t py-2 pl-4">
            <p>
              <span class="text-base">{{ t('pages.settings.general.privacy.discordRPC.' + option + '.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.general.privacy.discordRPC.' + option + '.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch" :checked="discord.options?.[option]" :aria-label="t('pages.settings.general.privacy.discordRPC.' + option + '.title')" @change="changeDiscordOption(option, ($event.target as HTMLInputElement).checked)">
            </div>
          </div>
          <AccountPrivacySettings class="border-t"/>
        </div>
      </div>
    </Card>
    <DownloadSettingsCard v-if="isApp"/>
  </div>
</template>