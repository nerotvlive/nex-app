<script setup lang="ts">
import {computed, nextTick, onMounted, provide, ref, watch} from "vue";
import {useAuthenticationStatus, WindowControls, ZyneonSettings} from "../assets/zyneon/scripts";
import {useI18n} from "vue-i18n";
const { t } = useI18n();
import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
import ModalDialog from "../components/shared/desktopelements/ModalDialog.vue";
import AccountManagerCard from "../components/shared/desktopelements/AccountManagerCard.vue";
import SkinFace from "../components/shared/desktopelements/SkinFace.vue";
import LibraryImport from "../components/shared/library/LibraryImport.vue";
import LibraryOverview from "../components/shared/library/LibraryOverview.vue";
import LibraryInstanceView from "../components/shared/library/LibraryInstanceView.vue";
import LibraryInstanceCreator from "../components/shared/library/LibraryInstanceCreator.vue";
import LibraryInstanceIcon from "../components/shared/library/LibraryInstanceIcon.vue";
import {INSTANCE_SEARCH, useInstances, useInstanceSync, type LocalInstance} from "../assets/zyneon/scripts/instances";
import {useRoute, useRouter} from "vue-router";
import {takeQuery} from "../assets/zyneon/scripts/query";
import {instanceSection, keepSectionFor, parseContentsTab, parseSection, setContentsTab} from "../assets/zyneon/scripts/libraryState";
import {exportRequest, instanceMenu, libraryNotice} from "../assets/zyneon/scripts/instanceMenu";
import PackExportDialog from "../components/shared/library/PackExportDialog.vue";
import Search from "../components/shared/search/Search.vue";
import {parseSearchParams} from "../assets/zyneon/scripts/search";
import {vContextMenu, type ContextMenuEntry} from "../assets/zyneon/scripts";
import {useNexApp3Import} from "../assets/zyneon/scripts/nexApp3Import";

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
const view = ref(new URLSearchParams(location.search).get("view") || localStorage.getItem(viewKEY) || "instance");
localStorage.setItem(viewKEY, view.value);
const setView = (id: string) => localStorage.setItem(viewKEY, (view.value = id));

const instanceKEY = "nexapp.neo.library.lastInstance";
const instance = ref(new URLSearchParams(location.search).get("instance") || localStorage.getItem(instanceKEY) || "");
localStorage.setItem(instanceKEY, instance.value);
const setInstance = (id: string) => localStorage.setItem(instanceKEY, (instance.value = id));

const {instances, loaded} = useInstances();
useInstanceSync();

const nexApp3 = useNexApp3Import();
const nexApp3Pending = nexApp3.pending;

/** Falls back to the overview page when the remembered instance doesn't exist anymore. */
watch([loaded, instances], () => {
  if (loaded.value && view.value === "instance" && !instances.value.some(entry => entry.id === instance.value)) {
    setView("overview");
  }
}, {immediate: true});

const route = useRoute();

const router = useRouter();

/** The search over the whole library, opened by the content lists of an instance. */
const librarySearch = ref<InstanceType<typeof Search> | null>(null);

provide(INSTANCE_SEARCH, (kind: string, tags: string[]) => {
  const target = view.value === "instance" && instance.value ? instance.value : null;
  librarySearch.value?.open(parseSearchParams(new URLSearchParams({category: kind, tags: tags.join(",")}).toString()), target);
});

/**
 * Follows links that name a view, an instance, a part of the instance view (`section`) or a tab of its contents
 * (`tab`), also while the page is kept open in a tab, then removes them from the address.
 */
watch(() => [route.path, route.query], () => {
  if (route.path !== "/library") {
    return;
  }
  const taken = takeQuery(router, route, ["view", "instance", "section", "tab"]);
  if (taken.instance) {
    setInstance(taken.instance);
  }
  if (taken.view) {
    setView(taken.view);
  }
  const section = parseSection(taken.section);
  if (section) {
    keepSectionFor(instance.value);
    instanceSection.value = section;
  }
  const tab = parseContentsTab(taken.tab);
  if (tab) {
    setContentsTab(instance.value, tab);
    instanceSection.value = "contents";
  }
}, {immediate: true});
const search = ref("");
/**
 * The instances in the list. Hidden instances only show up when they are searched for or open, so they can still be
 * found and shown again.
 */
const visibleInstances = computed(() => {
  const query = search.value.trim().toLowerCase();
  if (!query) {
    return instances.value.filter(entry => !entry.hidden || (view.value === "instance" && instance.value === entry.id));
  }
  return instances.value.filter(entry => entry.name.toLowerCase().includes(query));
});

function openInstance(id: string) {
  setInstance(id);
  setView("instance");
}

/**
 * @param entry an instance of the list
 * @returns its entries of the right-click menu
 */
const entryMenu = (entry: LocalInstance): ContextMenuEntry[] => [{id: "instance", label: entry.name, icon: "bi bi-box", children: instanceMenu(entry, {open: () => openInstance(entry.id)})}];

function onCreated(created: LocalInstance) {
  instanceCreator.value = false;
  openInstance(created.id);
}

const showInstanceCreator = async () => {
  if (instanceCreator.value) {
    instanceCreator.value = false
    await nextTick()
  }
  instanceCreator.value = true
}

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
  <div class="flex w-full h-full relative settings">
    <DesktopSideMenu class="h-full library-menu small zyn-ov-brighter" style="border-right: 1px solid var(--zyn-ov-brighter-200);">
      <template #top>
        <div class="flex items-center justify-between">
          <strong class="zyn-foreground-alt" style="padding: 0.475rem 1rem;">
            {{ t("pages.library.title") }}
          </strong>
          <div class="zyn-segmented mr-1">
            <button :class="{'active': view === 'overview'}" v-tooltip="t('pages.library.overview.title')" @click="setView('overview')">
              <i class="bi bi-house"></i>
            </button>
            <button :class="{'active': view === 'import'}" v-tooltip="t('tooltips.import')" @click="setView('import')">
              <i class="bi bi-arrow-down-square"></i>
            </button>
          </div>
        </div>
      </template>
      <template #center>
        <div class="flex pt-2">
          <button @click="showInstanceCreator()" class="zyn-btn darker compact flex-1">
            <i class="bi bi-plus-lg"></i>
            <span class="grow">{{ t("pages.library.menu.add") }}</span>
          </button>
          <a class="zyn-btn darker compact" style="width: fit-content; margin-left: 0;" v-tooltip="t('contextMenu.reload')" @click="WindowControls.reload">
            <i class="bi bi-arrow-clockwise"></i>
          </a>
        </div>
        <div style="border-bottom: 1px solid var(--zyn-ov-brighter-200);">
          <input type="text" class="zyn-btn darker compact outline-none w-full search-filter" v-model="search" :placeholder="t('pages.library.menu.search')">
        </div>
        <div class="slim-scroll flex flex-col h-full w-full overflow-hidden overflow-y-auto py-2">
          <button v-for="entry in visibleInstances" :key="entry.id" class="zyn-btn compact transparent w-full" :class="{'active-darker': view === 'instance' && instance === entry.id}" v-tooltip="entry.name" v-context-menu="() => entryMenu(entry)" @click="openInstance(entry.id)">
            <LibraryInstanceIcon :instance="entry"/>
            <span class="grow flex flex-col items-start min-w-0 text-start">
              <span class="truncate w-full">{{ entry.name }}</span>
            </span>
          </button>
        </div>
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
    <div class="library-content w-full overflow-hidden overflow-y-auto">
      <ModalDialog v-if="instanceCreator" class="zyn-solid" @close="instanceCreator = false" :title="t('pages.library.menu.add')" width="fit-content" :draggable="false">
        <LibraryInstanceCreator @created="onCreated" @import="instanceCreator = false; setView('import')"/>
      </ModalDialog>
      <LibraryImport v-if="view === 'import' || view === 'import'" @open="openInstance" @newInstance="showInstanceCreator()"/>
      <LibraryOverview v-if="view === 'overview'" @open="openInstance" @newInstance="showInstanceCreator()" @loginRequired="showAccountCard = true"/>
      <LibraryInstanceView v-if="view === 'instance'" :instance="instance" @newInstance="showInstanceCreator()" @seeInstances="setView('overview')" @deleted="setInstance('')" @renamed="setInstance" @loginRequired="showAccountCard = true"/>
    </div>
    <Search ref="librarySearch" transition hide-bar/>
    <PackExportDialog v-if="exportRequest" :key="exportRequest.instance.id + exportRequest.format"/>
    <div v-if="libraryNotice" class="library-notice zyn-br-md text-sm" :class="{'zyn-text-danger-alt': libraryNotice.error}" role="status">{{ t(libraryNotice.key, libraryNotice.params ?? {}) }}</div>
  </div>
  <ModalDialog v-if="nexApp3Pending.length && !showAccountCard" icon="bi bi-box-arrow-in-down" :title="t('pages.library.nexApp3.title')" width="min(30rem, 92vw)" :draggable="false" fixed :closable="false">
    <p class="py-2">{{ t('pages.library.nexApp3.message', {count: nexApp3Pending.length}, nexApp3Pending.length) }}</p>
    <ul class="nex-app-3-list slim-scroll text-sm zyn-foreground-alt">
      <li v-for="entry in nexApp3Pending" :key="entry.instance" class="truncate">{{ entry.name }}</li>
    </ul>
    <p class="py-2 text-xs zyn-foreground-alt">{{ t('pages.library.nexApp3.hint') }}</p>
    <template #footer>
      <div class="flex justify-end gap-2 w-full">
        <button type="button" class="zyn-btn compact darker" :disabled="nexApp3.busy.value" @click="nexApp3.answer(false)">{{ t('pages.library.nexApp3.keep') }}</button>
        <button type="button" class="zyn-btn compact accent" :disabled="nexApp3.busy.value" @click="nexApp3.answer(true)"><i class="bi bi-trash"></i>{{ t('pages.library.nexApp3.delete') }}</button>
      </div>
    </template>
  </ModalDialog>
  <ModalDialog :draggable="false" @close="showAccountCard = !loggedIn" v-if="showAccountCard" close-on-backdrop :title="t('pages.library.menu.accounts')" :closable="loggedIn">
    <p class="text-xs px-1 zyn-text-danger-alt" v-if="!loggedIn">{{ t("pages.library.menu.loginRequired") }}</p>
    <AccountManagerCard compact/>
  </ModalDialog>
</template>

<style scoped>
.nex-app-3-list {
  max-height: 10rem;
  overflow-y: auto;
  padding: 0 0.25rem;
}

.library-notice {
  position: absolute;
  right: 1rem;
  bottom: 1rem;
  max-width: min(28rem, 80%);
  padding: 0.5rem 0.75rem;
  background: var(--zyn-background);
  border: 1px solid var(--zyn-ov-brighter-200);
  z-index: 20;
}

body .side-menu .search-filter.zyn-btn.compact {
  width: calc(100% - 1rem);
  margin: 0 0.5rem 0.5rem;
  padding: 0 0.75rem 0.14rem;
  justify-content: flex-start;
}
</style>
