<script setup lang="ts">
import {useI18n} from "vue-i18n";
import ErrorPage from "../../../pages/errors/ErrorPage.vue";
import {getApiStatus, showUpdateDialog} from "../../../assets/zyneon/scripts";
const { t } = useI18n()

const isApp = getApiStatus().version.build !== "web-static";
</script>

<template>
  <ErrorPage v-if="!isApp" accent-color="-webkit-linear-gradient(#ffbaba, var(--zyn-accent))" :allow-game="false">
    <template #error>{{t("pages.download.title")}}</template>
    <template #error-code>NEX App</template>
    <template #message>{{ t('pages.download.text') }}</template>
    <template #buttons>
      <a href="https://github.com/nerotvlive/nex-app/releases/latest" target="_blank" class="zyn-btn accent">
        <i class="bi bi-download mr-0.5"></i>
        {{ t('pages.download.button') }}
      </a>
    </template>
  </ErrorPage>
  <ErrorPage v-if="isApp && getApiStatus().version.update" accent-color="-webkit-linear-gradient(#ffbaba, var(--zyn-accent))" :allow-game="false">
    <template #error><p></p></template>
    <template #error-code>{{ t('overlay.updater.title') }}</template>
    <template #message>{{ t('overlay.updater.text') }}</template>
    <template #buttons>
      <a class="zyn-btn accent" @click="showUpdateDialog(true)">{{ t('overlay.updater.update') }}</a>
    </template>
  </ErrorPage>
</template>