<script setup lang="ts">
import '../assets/zyneon/css/settings.css';
import {getApiStatus, isApp, reportIssue, useAuthenticationStatus, useTabTitle, ZyneonSettings} from "../assets/zyneon/scripts";
import {computed, nextTick, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {usePageQuery} from "../assets/zyneon/scripts/pageQuery";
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

/** The sections the settings search looks through, the update page and the actions are left out. */
const SEARCHABLE = ['general', 'appearance', 'search', 'skineditor', 'account', 'java', 'instance', 'experimental', 'about'];

/** Cards with more text than this (the license) only count with a matching title or row. */
const LONG_CARD_TEXT = 2000;

/** The text of the settings search in the menu. */
const query = ref("");

/** `true` while the settings search has text: every section is shown, filtered to the matching rows. */
const searching = computed(() => query.value.trim().length > 0);

/** The sections with at least one match of the search. */
const matched = ref<Set<string>>(new Set(SEARCHABLE));

/** The area with the sections, the search filters the rows inside it. */
const content = ref<HTMLElement | null>(null);

/**
 * @param text a text of the page
 * @returns it in lower case without accents, for matching
 */
const normalize = (text: string | null | undefined): string => (text ?? "").normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase();

/**
 * Hides every row, card and section that doesn't match the search and shows everything again without a search. A
 * card whose title matches stays whole. A setting that is in several sections (like the memory in Java and Instances)
 * is only shown the first time. Works on the rendered page, so every setting with a title is found.
 */
const applySearch = () => {
  const root = content.value;
  if (!root) return;
  root.querySelectorAll("[data-settings-miss]").forEach(element => element.removeAttribute("data-settings-miss"));
  if (!searching.value) {
    matched.value = new Set(SEARCHABLE);
    return;
  }
  const needle = normalize(query.value.trim());
  const found = new Set<string>();
  const seen = new Set<string>();
  root.querySelectorAll<HTMLElement>("[data-settings-view]").forEach(section => {
    let hits = 0;
    const cards = Array.from(section.querySelectorAll<HTMLElement>(".card")).filter(card => !card.parentElement?.closest(".card"));
    for (const card of cards) {
      const titleMatches = normalize(card.querySelector(".font-bold")?.textContent).includes(needle);
      const rows = Array.from(card.querySelectorAll<HTMLElement>("span.text-base"))
          .map(title => title.closest("p")?.parentElement)
          .filter((row): row is HTMLElement => !!row);
      if (titleMatches) {
        hits += Math.max(rows.length, 1);
        continue;
      }
      let rowHits = 0;
      for (const row of rows) {
        const title = normalize(row.querySelector("span.text-base")?.textContent).trim();
        if (normalize(row.textContent).includes(needle) && !seen.has(title)) {
          seen.add(title);
          rowHits++;
        } else {
          row.setAttribute("data-settings-miss", "");
        }
      }
      if (rowHits === 0) {
        const text = card.textContent ?? "";
        if (rows.length === 0 && text.length <= LONG_CARD_TEXT && normalize(text).includes(needle)) {
          hits++;
        } else {
          card.setAttribute("data-settings-miss", "");
        }
      }
      hits += rowHits;
    }
    if (hits > 0) {
      found.add(section.dataset.settingsView ?? "");
    } else {
      section.setAttribute("data-settings-miss", "");
    }
  });
  matched.value = found;
};

/** Runs the search again once the page settles, also after sections load their content later. */
let pendingSearch = 0;
const scheduleSearch = () => {
  window.clearTimeout(pendingSearch);
  pendingSearch = window.setTimeout(applySearch, 60);
};

const observer = new MutationObserver(() => {
  if (searching.value) scheduleSearch();
});

watch(query, async () => {
  await nextTick();
  applySearch();
  if (content.value) {
    observer.disconnect();
    if (searching.value) observer.observe(content.value, {childList: true, subtree: true, characterData: true});
  }
  if (searching.value) content.value?.scrollTo({top: 0});
});

onBeforeUnmount(() => {
  observer.disconnect();
  window.clearTimeout(pendingSearch);
});

/**
 * Opens a section from the menu and ends the search.
 *
 * @param id the section
 */
const openView = (id: string) => {
  query.value = "";
  setView(id);
};

const authStatus = useAuthenticationStatus();
const loggedIn = computed(() => authStatus.value.authenticated);
const username = computed(() => authStatus.value.active?.username ?? "");
const uuid = computed(() => authStatus.value.active?.uuid ?? "");

/** The open section lives in the address (`view`), so back and forward in the tab step through the sections. */
usePageQuery({
  path: "/settings",
  read: () => ({view: view.value}),
  apply: (state) => {
    if (state.view && SECTIONS[state.view]) setView(state.view);
  }
});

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
          <input v-model="query" type="text" class="zyn-btn darker compact outline-none settings-search" :placeholder="t('pages.settings.find.placeholder')" :aria-label="t('pages.settings.find.placeholder')" @keydown.esc="query = ''">

          <p>{{ t("pages.settings.menu.application") }}</p>
          <button class="zyn-btn darker compact" :class="[view === 'general' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('general')}]" @click="openView('general')">
            <i class="icon-cog"></i>
            <span class="grow">{{ t("pages.settings.menu.general") }}</span>
          </button>
          <button class="zyn-btn darker compact" :class="[view === 'appearance' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('appearance')}]" @click="openView('appearance')">
            <i class="icon-palette"></i>
            <span class="grow">{{ t("pages.settings.menu.appearance") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="[view === 'search' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('search')}]" @click="openView('search')">
            <i class="icon-search"></i>
            <span class="grow">{{ t("pages.settings.menu.search") }}</span>
          </button>
          <button class="zyn-btn darker compact" :class="[view === 'skineditor' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('skineditor')}]" @click="openView('skineditor')">
            <i class="icon-paintbrush"></i>
            <span class="grow">{{ t("pages.settings.menu.skineditor") }}</span>
          </button>
          <p>{{ t("pages.settings.menu.game") }}</p>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="[view === 'account' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('account')}]" @click="openView('account')">
            <i class="icon-circle-user"></i>
            <span class="grow">{{ t("pages.settings.menu.account") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="[view === 'java' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('java')}]" @click="openView('java')">
            <i class="icon-coffee"></i>
            <span class="grow">{{ t("pages.settings.menu.java") }}</span>
          </button>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="[view === 'instance' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('instance')}]" @click="openView('instance')">
            <i class="icon-gamepad-2"></i>
            <span class="grow">{{ t("pages.settings.menu.instance") }}</span>
          </button>
          <p>{{ t("pages.settings.menu.more") }}</p>
          <button :disabled="!isApp" class="zyn-btn darker compact" :class="[view === 'experimental' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('experimental')}]" @click="openView('experimental')">
            <i class="icon-wrench"></i>
            <span class="grow">{{ t("pages.settings.menu.tools") }}</span>
          </button>
          <button class="zyn-btn darker compact" :class="[view === 'about' && !searching ? 'active-darker' : '', {'settings-search-dim': searching && !matched.has('about')}]" @click="openView('about')">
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
    <div ref="content" class="flex flex-col w-full overflow-hidden overflow-y-auto relative" :class="{'settings-searching': searching}">
      <p v-if="searching && matched.size === 0" class="p-8 text-center opacity-60">{{ t('pages.settings.find.empty', {query: query.trim()}) }}</p>
      <div class="general-settings grow" data-settings-view="general" :data-search-label="searching ? t(SECTIONS.general.labelKey) : undefined" :class="view === 'general' || searching ? 'active' : 'hidden'">
        <GeneralSettings/>
      </div>
      <div class="appearance-settings grow" data-settings-view="appearance" :data-search-label="searching ? t(SECTIONS.appearance.labelKey) : undefined" :class="view === 'appearance' || searching ? 'active' : 'hidden'">
        <AppearanceSettings/>
      </div>
      <div class="search-settings grow" data-settings-view="search" :data-search-label="searching ? t(SECTIONS.search.labelKey) : undefined" :class="view === 'search' || searching ? 'active' : 'hidden'">
        <SearchSettings v-if="isApp"/>
      </div>
      <div class="skineditor-settings grow" data-settings-view="skineditor" :data-search-label="searching ? t(SECTIONS.skineditor.labelKey) : undefined" :class="view === 'skineditor' || searching ? 'active' : 'hidden'">
        <SkinEditorSettings v-if="view === 'skineditor' || searching"/>
      </div>
      <div class="java-settings grow" data-settings-view="java" :data-search-label="searching ? t(SECTIONS.java.labelKey) : undefined" :class="view === 'java' || searching ? 'active' : 'hidden'">
        <JavaSettings v-if="isApp && (view === 'java' || searching)"/>
      </div>
      <div class="account-settings grow" data-settings-view="account" :data-search-label="searching ? t(SECTIONS.account.labelKey) : undefined" :class="view === 'account' || searching ? 'active' : 'hidden'">
        <AccountSettings v-if="isApp"/>
      </div>
      <div class="instance-settings grow" data-settings-view="instance" :data-search-label="searching ? t(SECTIONS.instance.labelKey) : undefined" :class="view === 'instance' || searching ? 'active' : 'hidden'">
        <InstanceSettings v-if="isApp"/>
      </div>
      <div class="about-settings grow" data-settings-view="about" :data-search-label="searching ? t(SECTIONS.about.labelKey) : undefined" :class="view === 'about' || searching ? 'active' : 'hidden'">
        <AboutSettings/>
      </div>
      <div class="experimental-settings grow" data-settings-view="experimental" :data-search-label="searching ? t(SECTIONS.experimental.labelKey) : undefined" :class="view === 'experimental' || searching ? 'active' : 'hidden'">
        <ToolsSettings v-if="isApp"></ToolsSettings>
      </div>
      <div class="install-settings grow" :class="view === 'install' && !searching ? 'active' : 'hidden'">
        <InstallSettings v-if="view === 'install'"></InstallSettings>
      </div>
    </div>
  </div>
</template>

<style scoped>

</style>
