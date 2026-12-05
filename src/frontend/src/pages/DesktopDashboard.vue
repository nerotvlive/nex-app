<script setup lang="ts">
import {getApiStatus, useAuthenticationStatus, ZyneonSettings} from "../assets/zyneon/scripts";
import {computed, onMounted, ref} from "vue";
import BackendBrowserConnectCard from "../components/shared/desktopelements/BackendBrowserConnectCard.vue";
import Card from "../components/shared/desktopelements/Card.vue";
import titleImage from "../assets/zyneon/img/nex-app-title.png";
import titleImageInvert from "../assets/zyneon/img/nex-app-title-invert.png";
import {useI18n} from "vue-i18n";
import AccountManagerCard from "../components/shared/desktopelements/AccountManagerCard.vue";
import ModalDialog from "../components/shared/desktopelements/ModalDialog.vue";
import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
import SkinFace from "../components/shared/desktopelements/SkinFace.vue";

const { t } = useI18n();

const authStatus = useAuthenticationStatus();
const loggedIn = computed(() => authStatus.value.authenticated);
const username = computed(() => authStatus.value.active?.username ?? "");
const uuid = computed(() => authStatus.value.active?.uuid ?? "");
const showAccountCard = ref(false);
const isApp = getApiStatus().version.build !== "web-static";

onMounted(() => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
});

const conCardBg = "linear-gradient(var(--zyn-accent-trans), var(--zyn-ov-brighter-100))";
</script>

<template>
  <div class="flex w-full h-full relative">
    <DesktopSideMenu class="h-full library-menu small zyn-ov-brighter active" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
      <template #top>
        <div class="flex items-center" @mousedown.stop>
          <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
            {{ t("pages.dashboard.title") }}
          </strong>
        </div>
      </template>
      <template #center>
        <div></div>
      </template>
      <template #bottom>
        <div class="py-2 pb-0" style="border-top: 1px solid var(--zyn-ov-brighter-200);" @mousedown.stop>
          <button class="zyn-btn darker compact w-full" @click="showAccountCard = true">
            <SkinFace v-if="loggedIn" :size=24 :uuid="uuid" class="zyn-br-xs"/>
            <i v-else class="bi bi-person-circle"></i>
            <span v-if="loggedIn" class="grow">{{ username }}</span>
            <span v-else class="grow">{{ t("pages.library.menu.login") }}</span>
          </button>
        </div>
      </template>
    </DesktopSideMenu>
    <div class="library-content w-full overflow-hidden overflow-y-auto">

      <div class="w-full h-full flex p-4 max-w-screen-2xl mx-auto relative">
        <div v-if="isApp" class="w-full flex flex-col gap-4">
          <BackendBrowserConnectCard :backgroundOverride="conCardBg" closable/>
        </div>
        <div v-else class="pt-20 w-full flex flex-col gap-4">
          <Card borderOverride="none" backgroundOverride="var(--zyn-ov-brighter-100)" class="p-4 h-14 absolute top-4 left-0 right-0 mx-2">
            <div class="flex justify-between items-center h-full w-full">
              <img :src="ZyneonSettings.appearance.light ? titleImageInvert : titleImage" class="h-full w-auto" alt="NEX App Logo" />
              <div class="flex gap-2 text-xs md:text-sm lg:text-base">
                <button class="zyn-btn compact" @click="$router.push('/skins')">{{ t("menu.skins") }}</button>
                <button class="zyn-btn compact" @click="$router.push('/skins?view=editor')">{{ t("menu.skineditor") }}</button>
                <button class="zyn-btn compact accent" @click="$router.push('/download')">
                  <i class="bi bi-download"></i>
                  <span>{{ t("menu.download") }}</span>
                </button>
              </div>
            </div>
          </Card>
          <BackendBrowserConnectCard :backgroundOverride="conCardBg" closable/>
          <Card borderOverride="none" backgroundOverride="var(--zyn-bg-danger-trans)" class="p-4">
            <h1 class="text-xl pb-2 font-bold">{{ t("pages.dashboard.web.wip.title") }}</h1>
            <p>{{t("pages.dashboard.web.wip.description")}}</p>
          </Card>
        </div>
      </div>

    </div>
  </div>
  <ModalDialog :draggable="false" @close="showAccountCard = !loggedIn" v-if="showAccountCard" close-on-backdrop :title="t('pages.library.menu.accounts')">
    <AccountManagerCard compact/>
  </ModalDialog>
</template>