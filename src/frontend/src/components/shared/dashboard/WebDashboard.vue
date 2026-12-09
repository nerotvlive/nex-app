<script setup lang="ts">
import {ZyneonSettings} from "../../../assets/zyneon/scripts";
import titleImage from "../../../assets/zyneon/img/nex-app-title.png";
import titleImageInvert from "../../../assets/zyneon/img/nex-app-title-invert.png";
import Card from "../desktopelements/Card.vue";
import {useI18n} from "vue-i18n";

const { t } = useI18n();
</script>

<template>
  <div class="pt-22 p-4 w-full flex flex-col gap-4 max-w-7xl mx-auto relative">
    <Card borderOverride="none" backgroundOverride="var(--zyn-ov-brighter-100)" class="p-4 h-14 absolute top-4 left-2 right-2 mx-2">
      <div class="flex justify-between items-center h-full w-full">
        <img :src="ZyneonSettings.appearance.light ? titleImageInvert : titleImage" class="h-full w-auto" alt="NEX App Logo" />
        <div class="flex gap-2 text-xs md:text-sm lg:text-base">
          <button class="zyn-btn compact" @click="$router.push('/skins')">{{ t("menu.skins") }}</button>
          <button class="zyn-btn compact" @click="$router.push('/skins?view=editor')">{{ t("menu.skineditor") }}</button>
          <button class="zyn-btn compact accent" @click="$router.push('/download')">
            <i class="bi bi-download"></i>
            <span>{{ t("menu.download") }}</span>
          </button>
        </div>
      </div>
    </Card>
    <Card borderOverride="none" backgroundOverride="var(--zyn-bg-danger-trans)" class="p-4">
      <h1 class="text-xl pb-2 font-bold">{{ t("pages.dashboard.web.wip.title") }}</h1>
      <p>{{t("pages.dashboard.web.wip.description")}}</p>
    </Card>
  </div>
</template>

<style scoped>

</style>