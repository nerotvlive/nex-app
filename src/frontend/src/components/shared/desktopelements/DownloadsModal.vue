<script setup lang="ts">
import {useI18n} from "vue-i18n";
import ModalDialog from "./ModalDialog.vue";
const { t } = useI18n();
</script>

<template>
  <ModalDialog floating :closable="true">
    <template #header>
      <strong>{{ t('menu.downloads') }}</strong>
    </template>
    <template #default>

    </template>
    <template #footer>

    </template>
  </ModalDialog>
</template>