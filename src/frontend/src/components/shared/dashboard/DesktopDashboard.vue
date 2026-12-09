<script setup lang="ts">
import SkinFace from "../desktopelements/SkinFace.vue";
import {useAuthenticationStatus} from "../../../assets/zyneon/scripts";
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import DesktopSideMenu from "../DesktopSideMenu.vue";
import MenuBar from "../desktopelements/MenuBar.vue";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import AccountManagerCard from "../desktopelements/AccountManagerCard.vue";

const { t } = useI18n();

const authStatus = useAuthenticationStatus();
const loggedIn = computed(() => authStatus.value.authenticated);
const username = computed(() => authStatus.value.active?.username ?? "");
const uuid = computed(() => authStatus.value.active?.uuid ?? "");
const showAccountCard = ref(false);
</script>

<template>
  <div class="flex w-full h-full relative">
    <DesktopSideMenu class="h-full dashboard-menu small zyn-ov-brighter active" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
      <template #top>
        <div class="flex items-center">
          <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
            {{ t("pages.dashboard.title") }}
          </strong>
        </div>
      </template>
      <template #center>
        <div></div>
      </template>
      <template #bottom>
        <div class="py-2 pb-0" style="border-top: 1px solid var(--zyn-ov-brighter-200);">
          <button class="zyn-btn darker compact w-full" @click="showAccountCard = true">
            <SkinFace v-if="loggedIn" :size=24 :uuid="uuid" class="zyn-br-xs"/>
            <i v-else class="bi bi-person-circle"></i>
            <span v-if="loggedIn" class="grow">{{ username }}</span>
            <span v-else class="grow">{{ t("pages.library.menu.login") }}</span>
          </button>
        </div>
      </template>
    </DesktopSideMenu>
    <div class="dashboard-content w-full overflow-hidden overflow-y-auto">
      <div class="p-4">
        <MenuBar>
          <template #start>
            <div class="zyn-segmented">
              <button class="active">
                <strong>{{ t("pages.dashboard.title") }}</strong>
              </button>
              <router-link to="/discover"><button>
                <strong>{{ t("pages.discover.title") }}</strong>
              </button></router-link>
            </div>
          </template>
          <template #end>
            <div class="flex justify-end">
              <input type="text" class="zyn-input" :placeholder="t('pages.search.placeholder')">
            </div>
          </template>
        </MenuBar>
      </div>
    </div>
  </div>
  <ModalDialog :draggable="false" @close="showAccountCard = false" v-if="showAccountCard" close-on-backdrop :title="t('pages.library.menu.accounts')">
    <AccountManagerCard compact/>
  </ModalDialog>
</template>

<style scoped>

</style>