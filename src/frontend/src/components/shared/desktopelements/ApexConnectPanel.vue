<script setup lang="ts">
import CardStructured from "./CardStructured.vue";
import {useI18n} from "vue-i18n";

const { t } = useI18n();
</script>

<template>
  <CardStructured class="ml-2 mb-2 grow friends-card z-10" backgroundOverride="var(--zyn-background)">
    <template #header>
      <strong>{{ t('menu.friends') }}</strong>
    </template>
    <template #content>
      <div class="flex flex-col w-full justify-center items-center text-center">
        <CardStructured>
          <template #header>
            <strong class="zyn-text-danger-alt font-mono">FORBIDDEN</strong>
          </template>
          <template #content>
            <strong>Apex Connect</strong> is currently in development.<br>
            <br>You need a whitelisted account and the early access module to access its preview.<br>
            <br>Registration is not yet available.<br>
            <br>This NEX App build is not supported.
          </template>
        </CardStructured>
      </div>
    </template>
  </CardStructured>
</template>

<style scoped>

</style>