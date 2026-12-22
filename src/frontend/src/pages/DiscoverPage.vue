<script setup lang="ts">
import {computed, onMounted, ref} from "vue";
import {useAuthenticationStatus, ZyneonSettings} from "../assets/zyneon/scripts";
import AccountManagerCard from "../components/shared/desktopelements/AccountManagerCard.vue";
import ModalDialog from "../components/shared/desktopelements/ModalDialog.vue";
import {useI18n} from "vue-i18n";
import MenuBar from "../components/shared/desktopelements/MenuBar.vue";
import SkinSkull from "../components/shared/desktopelements/SkinSkull.vue";
import Search from "../components/shared/search/Search.vue";

const { t } = useI18n();

const authStatus = useAuthenticationStatus();
const loggedIn = computed(() => authStatus.value.authenticated);
const username = computed(() => authStatus.value.active?.username ?? "");
const uuid = computed(() => authStatus.value.active?.uuid ?? "");
const showAccountCard = ref(false);

onMounted(() => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
});
</script>

<template>
  <div class="flex w-full h-full relative">
    <div class="discover-content w-full overflow-hidden overflow-y-auto">
      <Search transition opened fix/>
      <div class="p-4 h-full">
        <MenuBar>
          <template #start>
            <div class="zyn-segmented">
              <router-link to="/dashboard"><button>
                {{ t("pages.dashboard.title") }}
              </button></router-link>
              <button class="active">
                {{ t("pages.discover.title") }}
              </button>
            </div>
          </template>
          <template #end>
            <div class="flex justify-end gap-2">
              <button class="w-8 h-8 flex justify-center items-center opacity-70 hover:opacity-100 transition cursor-pointer zyn-foreground-alt" @click="showAccountCard = true" :aria-describedby="username">
                <SkinSkull v-if="loggedIn" :uuid="uuid" :rotation="-15"/>
                <i v-else class="bi bi-person-circle text-lg"></i>
              </button>
            </div>
          </template>
        </MenuBar>
        <div class="p-4 flex flex-col gap-4 w-full h-full">
          <div class="flex flex-col gap-2 p-4 w-full h-full text-center justify-center items-center zyn-text-danger-alt text-6xl">
            <i class="bi bi-exclamation-triangle-fill"></i> W.I.P.
          </div>
        </div>
      </div>
    </div>
  </div>
  <ModalDialog :draggable="false" @close="showAccountCard = false" v-if="showAccountCard" close-on-backdrop :title="t('pages.library.menu.accounts')">
    <AccountManagerCard compact/>
  </ModalDialog>
</template>

<style>

</style>