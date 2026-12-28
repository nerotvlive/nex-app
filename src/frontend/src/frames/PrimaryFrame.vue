<script setup lang="ts">
  import DesktopTitlebar from "../components/shared/DesktopTitlebar.vue";
  import DesktopRootView from "../components/shared/DesktopRootView.vue";
  import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
  import Badge from "../components/shared/desktopelements/Badge.vue";
  import MeasurementOverlay from "../components/shared/desktopelements/MeasurementOverlay.vue";
  import {type Component, computed, defineComponent, h, KeepAlive, nextTick, onMounted, provide, ref, watch} from 'vue'
  import {isApp, openExternal, showUpdateDialog, ZyneonSettings} from "../assets/zyneon/scripts";
  import {useDiscordReporting} from "../assets/zyneon/scripts/discord";
  import SetupSteps from "../components/shared/setup/SetupSteps.vue";
  import {clearFreshNotifications, getApiStatus, getNotifications, markNotificationsSeen, unseenNotificationCategory} from "../assets/zyneon/scripts";
  import {useI18n} from "vue-i18n";
  import {downloadProgress, useDownloads, useSmoothProgress} from "../assets/zyneon/scripts/downloads";
  import { useRoute, useRouter } from 'vue-router';
  import titleImage from "../assets/zyneon/img/nex-app-title.png";
  import titleImageInvert from "../assets/zyneon/img/nex-app-title-invert.png";
  import titleIcon from "../assets/zyneon/img/nex-app-title-icon.png";
  import titleIconInvert from "../assets/zyneon/img/nex-app-title-icon-invert.png";
  import NotificationPanel from "../components/shared/desktopelements/NotificationPanel.vue";
  import UpdateDialog from "../components/shared/desktopelements/UpdateDialog.vue";
  import ContextMenuHost from "../components/shared/desktopelements/ContextMenuHost.vue";
  import TooltipHost from "../components/shared/desktopelements/TooltipHost.vue";
  import DebugOverlay from "../components/shared/desktopelements/DebugOverlay.vue";
  import TitlebarTabs from "../components/shared/TitlebarTabs.vue";
  import {activeTab, activeTabId, appTabs, historyStep, openTab, pageKey, pagePath, setHistoryNavigator, TAB_PAGE, tabHistory} from "../assets/zyneon/scripts/tabs.ts";
  import {isBrowserHistoryKey} from "../assets/zyneon/scripts/navigationGuard.ts";
  import {gamepadActive} from "../assets/zyneon/scripts/gamepad.ts";
  import {KEPT_PARAMS} from "../assets/zyneon/scripts/query";
  import {importPendingPack, pendingPackFiles} from "../assets/zyneon/scripts/packs";
  import {showLibraryNotice} from "../assets/zyneon/scripts/instanceMenu";

  const notifications = ref(false);
  const route = useRoute();
  const router = useRouter();

  useDiscordReporting(true);
  /** Whether the history of the browser has a page before and after the shown one, used without tabs. */
  const browserHistory = ref({back: false, forward: false});

  const updateHistoryButtons = () => {
    const state = window.history.state;
    browserHistory.value = {back: state?.back != null, forward: state?.forward != null};
  };

  watch(() => route.fullPath, updateHistoryButtons, {immediate: true, flush: "post"});
  const { t, n } = useI18n();

  const {state: downloads, unavailable} = useDownloads(isApp);
  const downloadCount = computed(() => downloads.value?.jobs.length ?? 0);
  const runningDownload = computed(() => {
    const first = downloads.value?.jobs[0];
    return unavailable.value || first?.paused ? undefined : first;
  });
  const downloadsLabel = computed(() => t("titlebar.downloads", {total: n(downloadCount.value)}));
  const runningProgress = useSmoothProgress(() => runningDownload.value ? downloadProgress(runningDownload.value) : undefined);
  const urlParams = new URLSearchParams(window.location.search);

  let forceTitlebar = false;
  if(urlParams.has("forceTitlebar")) {
    forceTitlebar = urlParams.get("forceTitlebar") === "true";
    localStorage.setItem("nexapp.neo.settings.titlebar.force",forceTitlebar+"");
  }
  if(localStorage.getItem("nexapp.neo.settings.titlebar.force")) {
    forceTitlebar = localStorage.getItem("nexapp.neo.settings.titlebar.force") === "true";
  }

  let hideTitlebar = false;
  if(urlParams.has("hideTitlebar")) {
    hideTitlebar = urlParams.get("hideTitlebar") === "true";
    if(hideTitlebar) {
      forceTitlebar = false;
    }
  }

  const withNavigation = computed(() => {
    return (route.path !== '/' && route.path !== '/intro' && route.path !== '/setup') && !((urlParams.has("hideNavigation") && urlParams.get("hideNavigation") === "true"));
  });

  /** The setup shows its steps in place of the navigation, with the title bar but without tabs. */
  const isSetup = computed(() => route.path === '/setup');

  const withTitlebar = computed(() => {
    return (((withNavigation.value || isSetup.value) && ZyneonSettings.showTitlebar) || forceTitlebar) && !hideTitlebar;
  });

  /** The app works with tabs, they are shown in its own title bar. */
  const withTabs = computed(() => isApp && withTitlebar.value && !isSetup.value);

  /** `true` if the back button has somewhere to go: in the history of the shown tab, without tabs in the browser history. */
  const canGoBack = computed(() => withTabs.value ? tabHistory.value.back : browserHistory.value.back);
  /** `true` if the forward button has somewhere to go. */
  const canGoForward = computed(() => withTabs.value ? tabHistory.value.forward : browserHistory.value.forward);

  /**
   * Goes back or forward in the history of the shown tab, without tabs in the history of the browser. Used by the
   * buttons of the title bar, Alt+Left/Right (Cmd+[ and Cmd+] on macOS), the side buttons of the mouse and the gamepad.
   *
   * @param direction where to go
   */
  function goInTabHistory(direction: "back" | "forward") {
    if (!withTabs.value) {
      if (direction === "back") router.back();
      else router.forward();
      return;
    }
    const page = historyStep(direction);
    if (page) void router.push(page);
  }

  setHistoryNavigator(goInTabHistory);

  /** `true` on macOS, where going back and forward is Cmd+[ and Cmd+]. */
  const onMac = /mac/i.test(navigator.userAgent);

  /**
   * Takes the shortcuts for back and forward before the browser of the window does: Alt+Left/Right, Cmd+[ and Cmd+] on
   * macOS (there Option+arrows move the caret by words) and the back and forward keys of some keyboards.
   *
   * @param event the key press
   */
  function onHistoryKey(event: KeyboardEvent) {
    if (event.shiftKey || !isBrowserHistoryKey(event, onMac)) return;
    const direction: "back" | "forward" = event.key === "ArrowLeft" || event.key === "[" || event.key === "BrowserBack" ? "back" : "forward";
    event.preventDefault();
    event.stopPropagation();
    goInTabHistory(direction);
  }

  /**
   * Takes the side buttons of the mouse (button 3 back, 4 forward): the press is held back so the browser of the window
   * doesn't go through its own history, the release goes back or forward in the tab.
   *
   * @param event the press or release
   */
  function onHistoryButton(event: MouseEvent) {
    if (event.button !== 3 && event.button !== 4) return;
    event.preventDefault();
    event.stopPropagation();
    if (event.type === "mouseup") goInTabHistory(event.button === 3 ? "back" : "forward");
  }

  /** The logo in the title bar, the small icon while tabs need the space. */
  const titleLogo = computed(() => {
    const light = ZyneonSettings.appearance.light;
    if (withTabs.value) return light ? titleIconInvert : titleIcon;
    return light ? titleImageInvert : titleImage;
  });

  /**
   * The tab whose page is shown. Every change of the page belongs to the shown tab; when another tab is chosen, it
   * follows only once the router shows the page of that tab, so a page is never kept under the wrong tab while the
   * router is still on the way.
   */
  const shownTabId = ref(activeTabId.value);
  watch(() => route.fullPath, () => {
    shownTabId.value = activeTabId.value;
  });
  watch(activeTabId, id => {
    const tab = activeTab();
    if (tab && pagePath(tab.path) === route.path) shownTabId.value = id;
  }, {immediate: true});

  /** The name under which the shown page is kept. */
  const shownPage = computed(() => pageKey(shownTabId.value, route.path));
  /** The pages that are kept while the app runs: the page of every tab, and the shown one. */
  const keptPages = computed(() => [...appTabs.value.map(tab => pageKey(tab.id, tab.path)), shownPage.value]);
  /** A named wrapper per kept page, the cache of kept pages drops pages by the name of their component. */
  const pageWrappers = new Map<string, Component>();
  /** How far each kept page was scrolled. */
  const pageScroll = new Map<string, number>();
  /** How far the scrolling areas inside each kept page were scrolled, for example the search results; KeepAlive moves a
   * hidden page out of the document, which resets them. */
  const innerScroll = new Map<string, [Element, number][]>();
  const pagesElement = ref<HTMLElement | null>(null);

  /**
   * @returns the page in a wrapper named after the page and its tab
   */
  const keptPage = (page: Component, key: string): Component => {
    let wrapper = pageWrappers.get(key);
    if (!wrapper) {
      wrapper = defineComponent({
        name: key,
        setup: () => {
          provide(TAB_PAGE, key);
          return () => h(page);
        }
      });
      pageWrappers.set(key, wrapper);
    }
    return wrapper;
  };

  /**
   * @param root the element of the shown page
   * @returns the scrolled areas inside it with how far they are scrolled
   */
  const scrolledAreas = (root: HTMLElement): [Element, number][] => {
    const areas: [Element, number][] = [];
    for (const area of root.querySelectorAll("*")) {
      if (area.scrollTop > 0) areas.push([area, area.scrollTop]);
    }
    return areas;
  };

  watch(keptPages, keys => {
    for (const key of [...pageWrappers.keys()]) {
      if (keys.includes(key)) continue;
      pageWrappers.delete(key);
      pageScroll.delete(key);
      innerScroll.delete(key);
    }
  });

  watch(() => withTabs.value ? shownPage.value : '', (key, previous) => {
    const element = pagesElement.value;
    if (!element) return;
    if (previous) {
      pageScroll.set(previous, element.scrollTop);
      innerScroll.set(previous, scrolledAreas(element));
    }
    void nextTick(() => {
      element.scrollTo({top: key ? pageScroll.get(key) ?? 0 : 0, behavior: "instant"});
      for (const [area, top] of key ? innerScroll.get(key) ?? [] : []) {
        if (area.isConnected) area.scrollTo({top, behavior: "instant"});
      }
    });
  });

  const unseenColors = {
    errors: "var(--zyn-danger)",
    warnings: "var(--zyn-warning)",
    announcements: "var(--zyn-accent)",
    news: "var(--zyn-foreground-alt)"
  };

  const unseenNotifications = computed(() => notifications.value ? null : unseenNotificationCategory(getNotifications()));

  watch(() => notifications.value && getNotifications(), (data) => {
    if (data) markNotificationsSeen(data);
    else clearFreshNotifications();
  });

  const showNotifications = () => {
    localStorage.setItem("nexapp.neo.settings.view.notifications", "true");
    ZyneonSettings.setMenuExpanded(false);
    notifications.value = true;
    if(isMobileViewport()) {
      hideNotifications();
    }
  }

  const hideNotifications = () => {
    localStorage.setItem("nexapp.neo.settings.view.notifications", "false");
    notifications.value = false;
  }

  const toggleNotifications = () => {
    if(notifications.value) {
      hideNotifications();
    } else {
      showNotifications();
    }
  }

  const isMobileViewport = (): boolean => {
    if (typeof window === 'undefined') return false; // Safe for SSR (Next.js, etc.)
    return window.matchMedia('(max-width: 767px)').matches;
  };

  const isMobile = ref(isMobileViewport());

  window.showNotifications = showNotifications;
  window.hideNotifications = hideNotifications;
  window.toggleNotifications = toggleNotifications;

  /**
   * Opens links of the app that are clicked with the middle button or with Ctrl/Cmd in a new tab of the app instead of
   * a browser window. Links to other sites are left alone.
   *
   * @param event the click
   */
  function openLinkInTab(event: MouseEvent) {
    const wantsTab = event.button === 1 || (event.button === 0 && (event.ctrlKey || event.metaKey));
    if (!wantsTab || !withTabs.value) return;
    const anchor = (event.target as Element | null)?.closest?.("a[href]") as HTMLAnchorElement | null;
    if (!anchor) return;
    const url = new URL(anchor.href, location.href);
    if (url.origin !== location.origin) return;
    event.preventDefault();
    event.stopPropagation();
    for (const key of KEPT_PARAMS) {
      url.searchParams.delete(key);
    }
    const tab = openTab(url.pathname + url.search + url.hash);
    void router.push(tab.path);
  }

  /**
   * Imports the modpack files the app was opened with: the library shows the progress and opens the new instance.
   */
  async function importOpenedPacks() {
    if (!isApp) return;
    const files = await pendingPackFiles().catch(() => []);
    for (const file of files) {
      await router.push("/library?view=overview");
      showLibraryNotice({key: "pages.library.menu.instance.importing", params: {name: file.name}, error: false, sticky: true});
      try {
        const result = await importPendingPack(file.path);
        showLibraryNotice({key: "pages.library.menu.instance.imported", params: {name: file.name}, error: false});
        await router.push(`/library?view=instance&instance=${encodeURIComponent(result.instanceId)}`);
      } catch {
        showLibraryNotice({key: "pages.library.menu.instance.importFailed", params: {name: file.name}, error: true});
      }
    }
  }

  window.nexPackFilesPending = () => void importOpenedPacks();

  onMounted(() => {
    ZyneonSettings.setSecondaryFrame(false);
    void importOpenedPacks();
    document.addEventListener("auxclick", openLinkInTab, true);
    document.addEventListener("click", openLinkInTab, true);
    window.addEventListener("keydown", onHistoryKey, true);
    window.addEventListener("mousedown", onHistoryButton, true);
    window.addEventListener("mouseup", onHistoryButton, true);

    if (localStorage.getItem("nexapp.neo.settings.view.notifications") === "true") {
      showNotifications();
    }
  })

  /** The build the update dialog was last shown for, so every new build asks only once per session. */
  let announcedBuild = "";

  watch(() => [getApiStatus().version.update, getApiStatus().version.latest] as const, ([update, latest]) => {
    if (update && latest !== announcedBuild) {
      announcedBuild = latest;
      showUpdateDialog(true);
    }
  }, {immediate: true});

</script>

<template>
  <div class="zyneon-desktop zyn-background-body" id="main" v-if="!isMobile">
    <DesktopTitlebar class="zyneon-desktop-titlebar" id="titlebar" :class="{'hidden': !withTitlebar, 'with-tabs': withTabs}">
      <template #start>
        <div class="w-full h-full gap-2 flex justify-start items-center min-w-0" :inert="!!getApiStatus().measure">
          <img alt="" class="z-n1 h-4 ml-3 shrink-0" :src="titleLogo">
          <div v-if="!isSetup" class="flex gap-1 shrink-0">
            <button type="button" class="titlebar-history icon-chevron-left" :class="canGoBack ? 'opacity-50 hover:opacity-100 cursor-pointer' : 'opacity-25 cursor-default'" :disabled="!canGoBack" v-tooltip="t('titlebar.back')" :aria-label="t('titlebar.back')" @click="goInTabHistory('back')"></button>
            <button type="button" class="titlebar-history icon-chevron-right" :class="canGoForward ? 'opacity-50 hover:opacity-100 cursor-pointer' : 'opacity-25 cursor-default'" :disabled="!canGoForward" v-tooltip="t('titlebar.forward')" :aria-label="t('titlebar.forward')" @click="goInTabHistory('forward')"></button>
          </div>
          <TitlebarTabs v-if="withTabs"/>
        </div>
      </template>
      <template #title>
        <div class="hidden"/>
      </template>
      <template #end>
        <div class="w-full h-full flex justify-end items-center gap-2 pr-3" :inert="!!getApiStatus().measure">
          <button v-if="getApiStatus().version.update" @click="showUpdateDialog(true);" class="zyn-btn compact scale-75"><span class="px-2 flex gap-3"><i class="icon-download zyn-text-accent-alt"/>{{t("pages.settings.menu.update")}}</span></button>
          <router-link v-if="runningDownload" to="/downloads" class="titlebar-downloads zyn-btn compact transparent text-sm"
                       :aria-label="downloadsLabel" v-tooltip="downloadsLabel">
            <i aria-hidden="true" class="icon-download"/>
            <progress class="zyn-progress" :value="runningProgress" :aria-label="t('pages.downloads.progress')"/>
            <span class="tabular-nums">{{ n(downloadCount) }}</span>
          </router-link>
          <Badge v-if="gamepadActive" background="var(--zyn-accent)" v-tooltip="t('gamepad.experimentalHint')">
            <span class="flex items-center gap-1.5"><i class="icon-gamepad-2" aria-hidden="true"></i><strong>{{ t('gamepad.experimental') }}</strong></span>
          </Badge>
          <Badge v-if="getApiStatus().measure" background="var(--zyn-accent)">
            <span class="flex items-center gap-1.5"><i class="icon-gauge" aria-hidden="true"></i><strong>{{ t('measurement.badge') }}</strong></span>
          </Badge>
          <Badge v-else-if="(getApiStatus().version.type !== 'stable' && getApiStatus().version.type !== 'no-backend') || getApiStatus().dev" :background="getApiStatus().dev ? 'var(--color-blue-500)' : 'var(--zyn-warning)'">
            <strong>{{getApiStatus().dev ? 'dev' : getApiStatus().version.type}}</strong>
          </Badge>
        </div>
      </template>
    </DesktopTitlebar>
    <UpdateDialog v-if="withNavigation"/>
    <ContextMenuHost/>
    <TooltipHost/>
    <DebugOverlay/>
    <MeasurementOverlay/>
    <DesktopRootView class="zyneon-desktop-view">
      <template #left>
       <SetupSteps v-if="isSetup" :class="{'rounded-border': withTitlebar}"/>
       <DesktopSideMenu data-tauri-drag-region id="navigation" data-gamepad-zone="menu" data-gamepad-tabs="main" class="desktop-side-menu flex-col" :class="{'rounded-border': withTitlebar,'hidden': !withNavigation}">
         <template #top>
           <button class="zyn-btn compact transparent" @click="ZyneonSettings.toggleMenuExpanded">
             <i class="icon-text-align-justify"></i>
             <span class="grow">{{ t('menu.toggle') }}</span>
           </button>
         </template>
         <template #center>
           <div class="flex flex-col pt-2">
             <router-link v-if="isApp" to="/dashboard" id="dashboard-button" class="zyn-btn compact transparent" active-class="active">
               <i class="icon-gallery-vertical-end"></i>
               <span class="grow">{{ t('menu.dashboard') }}</span>
             </router-link>
             <router-link v-if="!isApp" to="/dashboard" id="dashboard-button" class="zyn-btn compact transparent" active-class="active">
               <i class="icon-house"></i>
               <span class="grow">{{ t('menu.start') }}</span>
             </router-link>
             <router-link v-if="isApp" to="/discover" id="discover-button" class="zyn-btn compact transparent" active-class="active">
               <i class="icon-compass"></i>
               <span class="grow">{{ t('menu.discover') }}</span>
             </router-link>
             <router-link v-if="isApp" to="/library" id="library-button" class="zyn-btn compact transparent" active-class="active">
               <i class="icon-library"></i>
               <span class="grow">{{ t('menu.library') }}</span>
             </router-link>
             <router-link to="/skins" id="skins-button" class="zyn-btn compact transparent" active-class="active">
               <i class="icon-shirt"></i>
               <span class="grow">{{ t('menu.skins') }}</span>
             </router-link>
             <router-link v-if="!isApp" to="/download" id="download-button" class="zyn-btn compact transparent download" active-class="active">
               <i class="icon-download"></i>
               <span class="grow">{{ t('menu.download') }}</span>
             </router-link>
           </div>
         </template>
         <template #bottom>
           <div class="w-full pt-2">
             <button v-if="!isMobileViewport()" @click="toggleNotifications()" class="zyn-btn compact transparent" :class="{'active-alt': notifications && withNavigation}">
               <i class="icon-bell notification-bell" :class="{'unseen': unseenNotifications}" :style="unseenNotifications ? {'--notification-color': unseenColors[unseenNotifications]} : undefined"></i>
               <span class="grow">{{ t('menu.notifications') }}</span>
             </button>
             <hr class="opacity-20 mb-2">
             <router-link to="/downloads" v-if="isApp" id="downloads-button" class="zyn-btn compact transparent" active-class="active">
               <i class="icon-download download-icon" :class="{transferring: runningDownload}"></i>
               <span class="grow">{{ t('menu.downloads') }}</span>
             </router-link>
             <router-link to="/settings" id="settings-button" class="zyn-btn compact transparent" active-class="active">
               <i class="icon-bolt"></i>
               <span class="grow">{{ t('menu.settings') }}</span>
             </router-link>
           </div>
         </template>
       </DesktopSideMenu>
      </template>
      <template #extra-left>
        <div class="h-full flex flex-col" :class="{'active': notifications && withNavigation, 'full': !withTitlebar}" id="notifications">
          <NotificationPanel></NotificationPanel>
        </div>
      </template>
      <template #center>
        <div class="zyneon-desktop-content" :class="{'rounded-border': withTitlebar,'border-none': !withNavigation && !isSetup}">
          <div class="zyneon-desktop-content-background" />
          <div ref="pagesElement" class="zyneon-desktop-content-pages" data-gamepad-zone="content">
            <router-view v-slot="{ Component }">
              <KeepAlive v-if="withTabs && Component" :include="keptPages">
                <component :is="keptPage(Component, shownPage)" :key="shownPage"/>
              </KeepAlive>
              <component v-else :is="Component"/>
            </router-view>
          </div>
        </div>
      </template>
    </DesktopRootView>
  </div>
  <div class="zyneon-desktop zyn-background-body p-4" id="main" v-if="isMobile">
    <div class="flex flex-col w-full h-full justify-center items-center gap-2 text-center">
      <h1 class="text-xl">The NEX App is not supported on this device or browser.</h1>
      <p>If you proceed things may break, expect bugs, missing features and more issues.</p>
      <br>
      <div class="flex flex-col gap-2">
        <button @click="isMobile = false;" class="zyn-btn">Ignore and proceed</button>
        <button @click="openExternal('https://github.com/nerotvlive/nex-app/releases/latest')" class="zyn-btn accent">Downloads for supported devices</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
  .titlebar-history {
    display: flex;
    align-items: center;
    justify-content: center;
    width: 1.6rem;
    height: 1.6rem;
    border-radius: var(--zyn-br-sm);
    transition: var(--zyn-transition);
  }

  .titlebar-history:not(:disabled):hover {
    background: var(--zyn-hover);
  }

  body {
    .download {
      color: var(--zyn-accent-alt);
    }

    .download.active {
      color: var(--zyn-foreground-alt);
    }

    #notifications {
      min-width: 0;
      max-width: 0;
      width: 0;
      overflow: hidden;
      transition: all 0.15s ease-in-out;
      opacity: 0;
      height: 100%;

      .notifications-card {
        border-radius: var(--zyn-br-lg);
      }
    }

    #notifications.full {
      height: 100vh;

      .notifications-card {
        margin-top: 0.5rem;
      }
    }

    #notifications.full {
      .notifications-card {
        margin: 0;
        border-radius: 0;
        border: none !important;
      }

      .notifications-card {
        border-left: 1px solid var(--zyn-ov-brighter-200) !important;
      }
    }

    #notifications.active {
      min-width: 16rem;
      max-width: 16rem;
      width: 16rem;
      overflow: hidden;
      opacity: 1;
    }

    .hidden {
      display: none !important;
    }

    .border-none {
      border: none !important;
    }

    .zyneon-desktop {
      position: absolute;
      display: flex;
      flex-direction: column;
      width: 100%;
      height: 100%;

      .zyneon-desktop-view {

        .desktop-side-menu {
          height: 100vh;
          padding-top: 0.5rem;
        }

        .desktop-side-menu.rounded-border {
          height: 100%;
          padding-top: 0;
        }

        .zyneon-desktop-content {
          background: var(--zyn-background);
          width: 100%;
          height: 100vh;
          border-left: 1px solid var(--zyn-ov-brighter-200);
          position: relative;
          overflow: hidden;

          .zyneon-desktop-content-pages {
            position: absolute;
            height: 100%;
            width: 100%;
            overflow: hidden;
            overflow-y: auto;
            z-index: 2;
          }

          .zyneon-desktop-content-background {
            position: absolute;
            width: 100%;
            height: 100%;
            z-index: 1;
            background: var(--zyn-background-app);
            overflow: hidden;
          }

          .zyneon-desktop-content-background::after {
            content: "";
            position: absolute;
            z-index: 0;
            top: 0;
            left: 0;
            width: 100%;
            height: 100%;
            background: var(--zyn-background-body);
            opacity: 0.5;
          }
        }

        .zyneon-desktop-content.rounded-border {
          border-top-left-radius: var(--zyn-br-lg);
          border-top: 1px solid var(--zyn-ov-brighter-200);
          box-shadow: 0 0 1rem var(--zyn-ov-darker-700);
          height: 100%;
        }
      }
    }
  }

  .titlebar-downloads .zyn-progress { width: 3.5rem; }
  .titlebar-downloads .zyn-progress:indeterminate {
    background: repeating-linear-gradient(120deg, var(--zyn-accent-trans) 0 .25rem, var(--zyn-accent-alt) .25rem .4rem);
  }

  .download-icon { position: relative; display: inline-block; --notification-color: var(--zyn-accent); }

  .notification-bell {
    position: relative;
    display: inline-block;
    transform-origin: 50% 10%;
  }

  .notification-bell.unseen {
    color: var(--zyn-foreground-alt);
    animation: notification-wiggle 2s ease-in-out infinite;
  }

  .download-icon.transferring::after,
  .notification-bell.unseen::after {
    content: "";
    position: absolute;
    top: -0.1rem;
    right: -0.2rem;
    width: 0.45rem;
    height: 0.45rem;
    border-radius: 50%;
    background: var(--notification-color);
    box-shadow: 0 0 0.35rem var(--notification-color);
  }

  @keyframes notification-wiggle {
    0%, 30%, 100% {
      transform: rotate(0);
    }

    5% {
      transform: rotate(14deg);
    }

    10% {
      transform: rotate(-12deg);
    }

    15% {
      transform: rotate(8deg);
    }

    20% {
      transform: rotate(-5deg);
    }

    25% {
      transform: rotate(2deg);
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .notification-bell.unseen {
      animation: none;
    }
  }

  body.classic-menu {
    .zyneon-desktop {
      .zyneon-desktop-view {
        .zyneon-desktop-content {
          box-shadow: none;
        }

        .zyneon-desktop-content::after {
          content: "";
          position: absolute;
          inset: 0;
          z-index: 3;
          border-radius: inherit;
          box-shadow: inset 0.334rem 0.334rem 0.75rem var(--zyn-classic-menu-shadow);
          pointer-events: none;
        }
      }
    }
  }
</style>
