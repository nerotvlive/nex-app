<script setup lang="ts">
import Card from "../desktopelements/Card.vue";
import {useI18n} from "vue-i18n";
import LanguageSwitcher from "../desktopelements/LanguageSwitcher.vue";
import BackendBrowserConnectCard from "../desktopelements/BackendBrowserConnectCard.vue";
const { t } = useI18n();

</script>

<template>
  <div class="flex flex-col gap-4 px-4 py-5">
    <BackendBrowserConnectCard/>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-translate flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <div class="flex flex-col">
            <span class="font-bold">{{ t('pages.start.setup.language.title') }}</span>
          </div>
        </div>
        <div class="p-2">

          <p class="flex justify-between">
            <span>{{ t("pages.start.setup.language.description") }}</span>
            <LanguageSwitcher/>
          </p>
        </div>
      </div>
    </Card>
  </div>
</template>