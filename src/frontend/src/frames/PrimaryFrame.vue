<script setup lang="ts">
  import DesktopTitlebar from "../components/shared/DesktopTitlebar.vue";
  import DesktopRootView from "../components/shared/DesktopRootView.vue";
  import DesktopSideMenu from "../components/shared/DesktopSideMenu.vue";
  import Badge from "../components/shared/desktopelements/Badge.vue";
  import {computed, onMounted, ref, watch} from 'vue'
  import {openExternal, showUpdateDialog, WindowControls, ZyneonSettings} from "../assets/zyneon/scripts";
  import {clearFreshNotifications, getApiStatus, getNotifications, markNotificationsSeen, unseenNotificationCategory} from "../assets/zyneon/scripts";
  import {useI18n} from "vue-i18n";
  import {downloadProgress, useDownloads} from "../assets/zyneon/scripts/downloads";
  import { useRoute } from 'vue-router';
  import titleImage from "../assets/zyneon/img/nex-app-title.png";
  import titleImageInvert from "../assets/zyneon/img/nex-app-title-invert.png";
  import NotificationPanel from "../components/shared/desktopelements/NotificationPanel.vue";
  import UpdateDialog from "../components/shared/desktopelements/UpdateDialog.vue";
  import ApexConnectPanel from "../components/shared/desktopelements/ApexConnectPanel.vue";

  const notifications = ref(false);
  const friends = ref(false);
  const route = useRoute();
  const { t, n } = useI18n();
  const isApp = getApiStatus().version.build !== "web-static";
  const {state: downloads, unavailable} = useDownloads(isApp);
  const downloadCount = computed(() => downloads.value?.jobs.length ?? 0);
  const runningDownload = computed(() => {
    const first = downloads.value?.jobs[0];
    return unavailable.value || first?.paused ? undefined : first;
  });
  const downloadsLabel = computed(() => t("titlebar.downloads", {total: n(downloadCount.value)}));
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
    return (route.path !== '/' && route.path !== '/intro') && !((urlParams.has("hideNavigation") && urlParams.get("hideNavigation") === "true"));
  });

  const withTitlebar = computed(() => {
    return ((withNavigation.value && ZyneonSettings.isBorderless) || forceTitlebar) && !hideTitlebar;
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
    hideFriends();
    notifications.value = true;
    if(isMobileViewport()) {
      hideNotifications();
    }
  }

  const showFriends = () => {
    localStorage.setItem("nexapp.neo.settings.view.friends", "true");
    ZyneonSettings.setMenuExpanded(false);
    hideNotifications();
    friends.value = true;
    if(isMobileViewport()) {
      hideFriends();
    }
  }
  const hideNotifications = () => {
    localStorage.setItem("nexapp.neo.settings.view.notifications", "false");
    notifications.value = false;
  }

  const hideFriends = () => {
    localStorage.setItem("nexapp.neo.settings.view.friends", "false");
    friends.value = false;
  }

  const toggleNotifications = () => {
    if(notifications.value) {
      hideNotifications();
    } else {
      showNotifications();
    }
  }

  const toggleFriends = () => {
    if(friends.value) {
      hideFriends();
    } else {
      showFriends();
    }
  }

  const isMobileViewport = (): boolean => {
    if (typeof window === 'undefined') return false; // Safe for SSR (Next.js, etc.)
    return window.matchMedia('(max-width: 767px)').matches;
  };

  const isMobile = ref(isMobileViewport());

  window.showNotifications = showNotifications;
  window.showFriends = showFriends;
  window.hideNotifications = hideNotifications;
  window.hideFriends = hideFriends;
  window.toggleNotifications = toggleNotifications;
  window.toggleFriends = toggleFriends;

  onMounted(() => {
    ZyneonSettings.setSecondaryFrame(false);
    ZyneonSettings.migrateNativeFrame();

    if (localStorage.getItem("nexapp.neo.settings.view.notifications") === "true") {
      showNotifications();
    }
    
    if (localStorage.getItem("nexapp.neo.settings.view.friends") === "true") {
      showFriends();
    }

    if(getApiStatus().version.update) {
      showUpdateDialog(true);
    }
  })

</script>

<template>
  <div class="zyneon-desktop zyn-background-body" id="main" v-if="!isMobile">
    <DesktopTitlebar class="zyneon-desktop-titlebar" id="titlebar" :class="withTitlebar ? '' : 'hidden'">
      <template #additional-buttons>
        <button v-if="isApp" @click="toggleFriends()" :disabled="!friends" type="button" class="disabled:opacity-50 disabled:cursor-not-allowed" style="padding: 0 1rem; width: 2.5rem;"><i class="bi" :class="friends && withNavigation ? 'bi-people-fill text-white' : 'bi-people'"/></button>
      </template>
      <template #start>
        <div class="w-full h-full gap-2 flex justify-start items-center">
          <img alt="" class="z-n1 h-4 ml-3" :src="ZyneonSettings.appearance.light ? titleImageInvert : titleImage">
        </div>
      </template>
      <template #title>
        <div class="hidden"/>
      </template>
      <template #end>
        <div class="w-full h-full flex justify-end items-center gap-2 pr-3">
          <button @mousedown.stop v-if="getApiStatus().version.update" @click="showUpdateDialog(true);" class="zyn-btn compact scale-75"><span class="px-2 flex gap-3"><i class="bi bi-download zyn-text-accent-alt"/>{{t("pages.settings.menu.update")}}</span></button>
          <router-link v-if="runningDownload" to="/downloads" class="titlebar-downloads zyn-btn compact transparent text-sm"
                       :aria-label="downloadsLabel" :title="downloadsLabel" @mousedown.stop>
            <i aria-hidden="true" class="icon-download"/>
            <progress class="zyn-progress" :value="downloadProgress(runningDownload)" :aria-label="t('pages.downloads.progress')"/>
            <span class="tabular-nums">{{ n(downloadCount) }}</span>
          </router-link>
          <Badge v-if="(getApiStatus().version.type !== 'stable' && getApiStatus().version.type !== 'no-backend') || getApiStatus().dev" :background="getApiStatus().dev ? 'var(--color-blue-500)' : 'var(--zyn-warning)'">
            <strong>{{getApiStatus().dev ? 'dev' : getApiStatus().version.type}}</strong>
          </Badge>
        </div>
      </template>
    </DesktopTitlebar>
    <UpdateDialog v-if="withNavigation"/>
    <DesktopRootView class="zyneon-desktop-view">
      <template #left>
       <DesktopSideMenu id="navigation" data-gamepad-zone="menu" data-gamepad-tabs="main" class="desktop-side-menu flex-col" :class="{'rounded-border': withTitlebar,'hidden': !withNavigation}">
         <template #top>
           <a class="zyn-btn compact transparent" @mousedown.stop @click="ZyneonSettings.toggleMenuExpanded">
             <i class="icon-text-align-justify"></i>
             <span class="grow">{{ t('menu.toggle') }}</span>
           </a>
         </template>
         <template #center>
           <div class="flex flex-col pt-2">
             <router-link v-if="isApp" to="/dashboard" id="dashboard-button" class="zyn-btn compact transparent" active-class="active" @mousedown.stop>
               <i class="icon-gallery-vertical-end"></i>
               <span class="grow">{{ t('menu.dashboard') }}</span>
             </router-link>
             <router-link v-if="!isApp" to="/dashboard" id="dashboard-button" class="zyn-btn compact transparent" active-class="active" @mousedown.stop>
               <i class="bi bi-house-door"></i>
               <span class="grow">{{ t('menu.start') }}</span>
             </router-link>
             <router-link v-if="isApp" to="/discover" id="discover-button" class="zyn-btn compact transparent" active-class="active" @mousedown.stop>
               <i class="icon-compass"></i>
               <span class="grow">{{ t('menu.discover') }}</span>
             </router-link>
             <router-link v-if="isApp" to="/library" id="library-button" class="zyn-btn compact transparent" active-class="active" @mousedown.stop>
               <i class="icon-library"></i>
               <span class="grow">{{ t('menu.library') }}</span>
             </router-link>
             <router-link to="/skins" id="skins-button" class="zyn-btn compact transparent" active-class="active" @mousedown.stop>
               <i class="icon-shirt"></i>
               <span class="grow">{{ t('menu.skins') }}</span>
             </router-link>
             <router-link v-if="!isApp" to="/download" id="download-button" class="zyn-btn compact transparent download" active-class="active" @mousedown.stop>
               <i class="icon-download"></i>
               <span class="grow">{{ t('menu.download') }}</span>
             </router-link>
           </div>
         </template>
         <template #bottom>
           <div class="w-full pt-2">
             <a v-if="isApp" @click="hideFriends();" class="disabled zyn-btn compact transparent" :class="{'active-alt': friends && withNavigation, 'hidden': withTitlebar || !withNavigation}" @mousedown.stop>
               <i class="bi" :class="friends ? 'bi-people-fill text-white' : 'bi-people'"></i>
               <span class="grow">{{ t('menu.friends') }}</span>
             </a>
             <a v-if="!isMobileViewport()" @click="toggleNotifications()" class="zyn-btn compact transparent" :class="{'active-alt': notifications && withNavigation}" @mousedown.stop>
               <i class="icon-bell notification-bell" :class="{'unseen': unseenNotifications}" :style="unseenNotifications ? {'--notification-color': unseenColors[unseenNotifications]} : undefined"></i>
               <span class="grow">{{ t('menu.notifications') }}</span>
             </a>
             <hr class="opacity-20 mb-2" @mousedown.stop>
             <router-link to="/downloads" v-if="isApp" id="downloads-button" class="zyn-btn compact transparent" active-class="active" @mousedown.stop>
               <i class="icon-download download-icon" :class="{transferring: runningDownload}"></i>
               <span class="grow">{{ t('menu.downloads') }}</span>
             </router-link>
             <router-link to="/settings" id="settings-button" class="zyn-btn compact transparent" active-class="active" @mousedown.stop>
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
        <div class="zyneon-desktop-content" :class="{'rounded-border': withTitlebar,'border-none': !withNavigation,'friends': friends}">
          <div class="zyneon-desktop-content-background" />
          <div class="zyneon-desktop-content-pages" data-gamepad-zone="content">
            <router-view />
          </div>
        </div>
      </template>
      <template #right>
        <div class="h-full flex flex-col" :class="{'active': friends && withNavigation, 'full': !withTitlebar}" id="friends">
          <ApexConnectPanel/>
        </div>
      </template>
    </DesktopRootView>
  </div>
  <div class="zyneon-desktop zyn-background-body p-4" id="main" v-if="isMobile" @mousedown="WindowControls.startDrag()">
    <div class="flex flex-col w-full h-full justify-center items-center gap-2 text-center">
      <h1 class="text-xl">The NEX App is not supported on this device or browser.</h1>
      <p>If you proceed things may break, expect bugs, missing features and more issues.</p>
      <br>
      <div class="flex flex-col gap-2">
        <button @mousedown.stop @click="isMobile = false;" class="zyn-btn">Ignore and proceed</button>
        <button @mousedown.stop @click="openExternal('https://github.com/nerotvlive/nex-app/releases/latest')" class="zyn-btn accent">Downloads for supported devices</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
  body {
    .download {
      color: var(--zyn-accent-alt);
    }

    .download.active {
      color: var(--zyn-foreground-alt);
    }

    #notifications, #friends {
      min-width: 0;
      max-width: 0;
      width: 0;
      overflow: hidden;
      transition: all 0.15s ease-in-out;
      opacity: 0;
      height: 100%;

      .notifications-card, .friends-card {
        border-radius: var(--zyn-br-lg);
      }

      .friends-card {
        margin: 0;
        border-radius: 0;
        border: none !important;
        border-top: 1px solid var(--zyn-ov-brighter-200) !important;
      }
    }

    #notifications.full, #friends.full {
      height: 100vh;

      .notifications-card, .friends-card {
        margin-top: 0.5rem;
      }
    }

    #friends.full, #notifications.full {
      .friends-card, .notifications-card {
        margin: 0;
        border-radius: 0;
        border: none !important;
      }

      .notifications-card {
        border-left: 1px solid var(--zyn-ov-brighter-200) !important;
      }
    }

    #notifications.active, #friends.active {
      min-width: 16rem;
      max-width: 16rem;
      width: 16rem;
      overflow: hidden;
      opacity: 1;
    }

    #friends.active.full {
      margin: 0;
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
          box-shadow: 0 0 1rem var(--zyn-ov-darker-700);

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
          height: 100%;
        }

        .zyneon-desktop-content.friends {
          border-right: 1px solid var(--zyn-ov-brighter-200);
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
