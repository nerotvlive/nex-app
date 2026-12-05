<script setup lang="ts">
import {computed, onMounted, ref, watch} from "vue";
import {useAuthenticationStatus, ZyneonSettings} from "../assets/zyneon/scripts";
import AccountManagerCard from "../components/shared/desktopelements/AccountManagerCard.vue";
import ModalDialog from "../components/shared/desktopelements/ModalDialog.vue";
import {useI18n} from "vue-i18n";
import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
import SkinFace from "../components/shared/desktopelements/SkinFace.vue";

const { t } = useI18n();

const authStatus = useAuthenticationStatus();
const loggedIn = computed(() => authStatus.value.authenticated);
const username = computed(() => authStatus.value.active?.username ?? "");
const uuid = computed(() => authStatus.value.active?.uuid ?? "");
const showAccountCard = ref(!loggedIn.value);

watch(loggedIn, (now) => {
  if (!now) showAccountCard.value = true;
});

onMounted(() => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
});
</script>

<template>
  <div class="flex w-full h-full relative">
    <DesktopSideMenu class="h-full library-menu small zyn-ov-brighter active" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
      <template #top>
        <div class="flex items-center" @mousedown.stop>
          <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
            {{ t("pages.discover.title") }}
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

    </div>
  </div>
  <ModalDialog :draggable="false" @close="showAccountCard = !loggedIn" v-if="showAccountCard" close-on-backdrop :title="t('pages.library.menu.accounts')" :closable="loggedIn">
    <p class="text-xs px-1 zyn-text-danger-alt" v-if="!loggedIn">{{ t("pages.library.menu.loginRequired") }}</p>
    <AccountManagerCard compact/>
  </ModalDialog>
</template>

<style>

</style>