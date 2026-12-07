<script setup lang="ts">
import {computed, nextTick, onMounted, ref, watch} from "vue";
import {useAuthenticationStatus, WindowControls, ZyneonSettings} from "../assets/zyneon/scripts";
import {useI18n} from "vue-i18n";
const { t } = useI18n();
import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
import ModalDialog from "../components/shared/desktopelements/ModalDialog.vue";
import AccountManagerCard from "../components/shared/desktopelements/AccountManagerCard.vue";
import SkinFace from "../components/shared/desktopelements/SkinFace.vue";
import LibraryHome from "../components/shared/library/LibraryHome.vue";
import LibraryOverview from "../components/shared/library/LibraryOverview.vue";
import LibraryInstanceView from "../components/shared/library/LibraryInstanceView.vue";
import LibraryInstanceCreator from "../components/shared/library/LibraryInstanceCreator.vue";

const authStatus = useAuthenticationStatus();
const loggedIn = computed(() => authStatus.value.authenticated);
const username = computed(() => authStatus.value.active?.username ?? "");
const uuid = computed(() => authStatus.value.active?.uuid ?? "");
const showAccountCard = ref(!loggedIn.value);
watch(loggedIn, (now) => {
  if (!now) showAccountCard.value = true;
});

const instanceCreator = ref(false);

const viewKEY = "nexapp.neo.library.lastView";
const view = ref(new URLSearchParams(location.search).get("view") || localStorage.getItem(viewKEY) || "home");
localStorage.setItem(viewKEY, view.value);
const setView = (id: string) => localStorage.setItem(viewKEY, (view.value = id));

const instanceKEY = "nexapp.neo.library.lastInstance";
const instance = ref(new URLSearchParams(location.search).get("instance") || localStorage.getItem(instanceKEY) || "");
localStorage.setItem(instanceKEY, instance.value);
//const setInstance = (id: string) => localStorage.setItem(instanceKEY, (instance.value = id));

const showInstanceCreator = async () => {
  if (instanceCreator.value) {
    instanceCreator.value = false
    await nextTick()
  }
  instanceCreator.value = true
}

setView('instance');
onMounted(()=>{
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
  const header = document.querySelector('.library-menu');
  if(header) {
    header.classList.add('animates');
    header.classList.add('active');
  }
})
</script>

<template>
  <div class="flex w-full h-full relative">
    <DesktopSideMenu class="h-full library-menu small zyn-ov-brighter" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
      <template #top>
        <div class="flex items-center justify-between" @mousedown.stop>
          <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
            {{ t("pages.library.title") }}
          </strong>
          <div class="zyn-segmented mr-1">
            <button :class="{'active': view === 'home'}" @click="setView('home')">
              <i class="bi bi-house"></i>
            </button>
            <button :class="{'active': view === 'overview'}" @click="setView('overview')">
              <i class="bi bi-grid"></i>
            </button>
          </div>
        </div>
      </template>
      <template #center>
        <div class="flex pt-2" @mousedown.stop>
          <button @click="showInstanceCreator()" class="zyn-btn darker compact flex-1">
            <i class="bi bi-plus-lg"></i>
            <span class="grow">{{ t("pages.library.menu.add") }}</span>
          </button>
          <a class="zyn-btn darker compact" style="width: fit-content; margin-left: 0;" @click="WindowControls.reload">
            <i class="bi bi-arrow-clockwise"></i>
          </a>
        </div>
        <div style="border-bottom: 1px solid var(--zyn-ov-brighter-200);" @mousedown.stop>
          <input type="text" class="zyn-btn darker compact outline-none w-full" :placeholder="t('pages.library.menu.search')">
        </div>
        <div class="flex flex-col h-full w-full overflow-hidden overflow-y-auto" @mousedown.stop>

        </div>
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
      <ModalDialog v-if="instanceCreator" @close="instanceCreator = false" :title="t('pages.library.menu.add')" width="fit-content" :draggable="false">
        <LibraryInstanceCreator/>
      </ModalDialog>
      <LibraryHome v-if="view === 'home'"/>
      <LibraryOverview v-if="view === 'overview'"/>
      <LibraryInstanceView v-if="view === 'instance'" :instance="instance" @newInstance="showInstanceCreator()" @seeInstances="view = 'overview'"/>
    </div>
  </div>
  <ModalDialog :draggable="false" @close="showAccountCard = !loggedIn" v-if="showAccountCard" close-on-backdrop :title="t('pages.library.menu.accounts')" :closable="loggedIn">
    <p class="text-xs px-1 zyn-text-danger-alt" v-if="!loggedIn">{{ t("pages.library.menu.loginRequired") }}</p>
    <AccountManagerCard compact/>
  </ModalDialog>
</template>