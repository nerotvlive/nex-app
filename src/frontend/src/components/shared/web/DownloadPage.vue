<script setup lang="ts">
import {useI18n} from "vue-i18n";
import ErrorPage from "../../../pages/errors/ErrorPage.vue";
const { t } = useI18n()
</script>

<template>
  <ErrorPage accent-color="-webkit-linear-gradient(#ffbaba, var(--zyn-accent))" :allow-game="false">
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
</template>