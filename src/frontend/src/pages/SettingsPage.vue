<script setup lang="ts">
import '../assets/zyneon/css/settings.css';
import {getApiStatus, isApp, reportIssue, useAuthenticationStatus, useTabTitle, ZyneonSettings} from "../assets/zyneon/scripts";
import {computed, onMounted, ref} from "vue";
import {useRoute as usePageRoute, useRouter as usePageRouter} from "vue-router";
import {takeQuery} from "../assets/zyneon/scripts/query";
import {useI18n} from "vue-i18n";
import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
import ToolsSettings from "../components/shared/settings/ToolsSettings.vue";
import GeneralSettings from "../components/shared/settings/GeneralSettings.vue";
import AppearanceSettings from "../components/shared/settings/AppearanceSettings.vue";
import JavaSettings from "../components/shared/settings/JavaSettings.vue";
import AccountSettings from "../components/shared/settings/AccountSettings.vue";
import InstanceSettings from "../components/shared/settings/InstanceSettings.vue";
import AboutSettings from "../components/shared/settings/AboutSettings.vue";
import SkinEditorSettings from "../components/shared/settings/SkinEditorSettings.vue";
import SearchSettings from "../components/shared/settings/SearchSettings.vue";
import InstallSettings from "../components/shared/settings/InstallSettings.vue";
import SkinFace from "../components/shared/desktopelements/SkinFace.vue";
const { t } = useI18n();


const view = ref("general");

/** The name in the menu and the icon of each section, a tab of the app is named after the open section. */
const SECTIONS: Record<string, { labelKey: string, icon: string }> = {
  general: {labelKey: 'pages.settings.menu.general', icon: 'icon-cog'},
  appearance: {labelKey: 'pages.settings.menu.appearance', icon: 'icon-palette'},
  search: {labelKey: 'pages.settings.menu.search', icon: 'icon-search'},
  skineditor: {labelKey: 'pages.settings.menu.skineditor', icon: 'icon-paintbrush'},
  account: {labelKey: 'pages.settings.menu.account', icon: 'icon-circle-user'},
  java: {labelKey: 'pages.settings.menu.java', icon: 'icon-coffee'},
  instance: {labelKey: 'pages.settings.menu.instance', icon: 'icon-gamepad-2'},
  experimental: {labelKey: 'pages.settings.menu.tools', icon: 'icon-wrench'},
  about: {labelKey: 'pages.settings.menu.about', icon: 'icon-circle-help'},
  install: {labelKey: 'pages.settings.menu.update', icon: 'icon-download'},
  setup: {labelKey: 'pages.settings.menu.setup', icon: 'icon-list-restart'}
};

useTabTitle(() => {
  const section = SECTIONS[view.value];
  return section ? t(section.labelKey) : null;
}, () => SECTIONS[view.value]?.icon ?? null);

const setView = (id:string) => {
  localStorage.setItem("nexapp.neo.settings.lastView", id);
  view.value = id;
}

const lastView = localStorage.getItem("nexapp.neo.settings.lastView");
if (lastView) {
  setView(lastView);
} else {
  setView("general");
}

const authStatus = useAuthenticationStatus();
const loggedIn = computed(() => authStatus.value.authenticated);
const username = computed(() => authStatus.value.active?.username ?? "");
const uuid = computed(() => authStatus.value.active?.uuid ?? "");

const pageRoute = usePageRoute();
const pageRouter = usePageRouter();
const urlParams = new URLSearchParams(window.location.search);
const paramsView = urlParams.get("view");

/** The view of the link was read above, it is removed from the address so it doesn't stick to the tab. */
onMounted(() => takeQuery(pageRouter, pageRoute, ["view"]));
if(paramsView) {
  view.value = paramsView;
}

onMounted(()=>{
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
  const header = document.querySelector('.settings-menu');
  if(header) {
    header.classList.add('animates');
    header.classList.add('active');
  }
})
</script>

<template>
  <div class="flex w-full h-full settings">
    <DesktopSideMenu class="h-full settings-menu small zyn-ov-brighter" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
      <template #top>
        <div class="flex items-center">
          <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
            {{ t("pages.settings.title") }}
          </strong>
        </div>
      </template>
      <template #center>
        <div class="slim-scroll flex flex-col h-full w-full pt-2 overflow-hidden overflow-y-auto" data-gamepad-zone="settings-menu" data-gamepad-tabs="page">
          <p>{{ t("pages.settings.menu.application") }}</p>
          <button class="zyn-btn darker compact" :class="view === 'general' ? 'active-darker' : ' '" @click="setView('general')">
            <i class="icon-cog"></i>
            <span class="grow">{{ t("pages.settings.menu.general") }}</span>
          </button>
          <button class="zyn-btn darker compact" :class="view === 'appearance' ? 'active-darker' : ' '" @click="setView('appearance')">
            <i class="icon-palette"></i>
            <span class="grow">{{ t("pages.settings.menu.appearance") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="view === 'search' ? 'active-darker' : ' '" @click="setView('search')">
            <i class="icon-search"></i>
            <span class="grow">{{ t("pages.settings.menu.search") }}</span>
          </button>
          <button class="zyn-btn darker compact" :class="view === 'skineditor' ? 'active-darker' : ' '" @click="setView('skineditor')">
            <i class="icon-paintbrush"></i>
            <span class="grow">{{ t("pages.settings.menu.skineditor") }}</span>
          </button>
          <p>{{ t("pages.settings.menu.game") }}</p>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="view === 'account' ? 'active-darker' : ' '" @click="setView('account')">
            <i class="icon-circle-user"></i>
            <span class="grow">{{ t("pages.settings.menu.account") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="view === 'java' ? 'active-darker' : ' '" @click="setView('java')">
            <i class="icon-coffee"></i>
            <span class="grow">{{ t("pages.settings.menu.java") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="view === 'instance' ? 'active-darker' : ' '" @click="setView('instance')">
            <i class="icon-gamepad-2"></i>
            <span class="grow">{{ t("pages.settings.menu.instance") }}</span>
          </button>
          <p>{{ t("pages.settings.menu.more") }}</p>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="view === 'experimental' ? 'active-darker' : ' '" @click="setView('experimental')">
            <i class="icon-wrench"></i>
            <span class="grow">{{ t("pages.settings.menu.tools") }}</span>
          </button>
          <button class="zyn-btn darker compact" :class="view === 'about' ? 'active-darker' : ' '" @click="setView('about')">
            <i class="icon-circle-help"></i>
            <span class="grow">{{ t("pages.settings.menu.about") }}</span>
          </button>
        </div>
      </template>
      <template #bottom>
        <div class="pt-2 pb-1">
          <p>{{ t("pages.settings.menu.actions") }}</p>
          <button v-if="!isApp || getApiStatus().version.update" class="zyn-btn accent compact" @click="view = 'install'">
            <i class="icon-download"></i>
            <span class="grow">{{ isApp ? t("pages.settings.menu.update") : t("menu.download") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="view === 'report' ? 'active-alt' : ''" @click="reportIssue('','')">
            <i class="icon-bug"></i>
            <span class="grow">{{ t("buttons.issue") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" @click="pageRouter.push('/setup')">
            <i class="icon-list-restart"></i>
            <span class="grow">{{ t("pages.settings.menu.setup") }}</span>
          </button>
        </div>
        <div class="py-2 pb-0" style="border-top: 1px solid var(--zyn-ov-brighter-200);">
          <button class="zyn-btn darker compact w-full" @click="view = 'account'">
            <SkinFace v-if="loggedIn" :size=24 :uuid="uuid" class="zyn-br-xs"/>
            <i v-else class="icon-circle-user"></i>
            <span v-if="loggedIn" class="grow">{{ username }}</span>
            <span v-else class="grow">{{ t("pages.library.menu.login") }}</span>
          </button>
        </div>
      </template>
    </DesktopSideMenu>
    <div class="flex flex-col w-full overflow-hidden overflow-y-auto relative">
      <div class="general-settings grow" :class="view === 'general' ? 'active' : 'hidden'">
        <GeneralSettings/>
      </div>
      <div class="appearance-settings grow" :class="view === 'appearance' ? 'active' : 'hidden'">
        <AppearanceSettings/>
      </div>
      <div class="search-settings grow" :class="view === 'search' ? 'active' : 'hidden'">
        <SearchSettings v-if="isApp"/>
      </div>
      <div class="skineditor-settings grow" :class="view === 'skineditor' ? 'active' : 'hidden'">
        <SkinEditorSettings v-if="view === 'skineditor'"/>
      </div>
      <div class="java-settings grow" :class="view === 'java' ? 'active' : 'hidden'">
        <JavaSettings v-if="isApp && view === 'java'"/>
      </div>
      <div class="account-settings grow" :class="view === 'account' ? 'active' : 'hidden'">
        <AccountSettings v-if="isApp"/>
      </div>
      <div class="instance-settings grow" :class="view === 'instance' ? 'active' : 'hidden'">
        <InstanceSettings v-if="isApp"/>
      </div>
      <div class="about-settings grow" :class="view === 'about' ? 'active' : 'hidden'">
        <AboutSettings/>
      </div>
      <div class="experimental-settings grow" :class="view === 'experimental' ? 'active' : 'hidden'">
        <ToolsSettings v-if="isApp"></ToolsSettings>
      </div>
      <div class="install-settings grow" :class="view === 'install' ? 'active' : 'hidden'">
        <InstallSettings v-if="view === 'install'"></InstallSettings>
      </div>
    </div>
  </div>
</template>

<style scoped>

</style>
