<script setup lang="ts">
import Card from "./Card.vue";
import LanguageSwitcher from "./LanguageSwitcher.vue";
import {useI18n} from "vue-i18n";

const { t } = useI18n();
</script>

<template>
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
</template>

<style scoped>

</style>