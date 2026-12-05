<script setup lang="ts">
import CardStructured from "./CardStructured.vue";
import {useI18n} from "vue-i18n";
import {computed} from "vue";
import {useApexConnect} from "../../../assets/zyneon/scripts";

const { t, locale } = useI18n();
const apex = useApexConnect();

const dotClass = computed(() => {
  switch (apex.value.status) {
    case 'connected': return 'connected';
    case 'connecting': return 'connecting';
    case 'offline': return 'offline';
    default: return 'blocked';
  }
});

const formatTime = (value: string | null) => value ? new Date(value).toLocaleString(locale.value) : '';
</script>

<template>
  <CardStructured class="ml-2 mb-2 grow friends-card z-10" backgroundOverride="var(--zyn-background)">
    <template #header>
      <strong>{{ t('menu.friends') }}</strong>
    </template>
    <template #content>
      <div v-if="apex.enabled" class="flex flex-col w-full gap-2 p-2 text-sm">
        <div class="flex items-center gap-2">
          <span class="apex-dot" :class="dotClass"></span>
          <strong>Apex Connect</strong>
        </div>
        <p>{{ t('panels.apexConnect.status.' + apex.status) }}</p>
        <p v-if="apex.status === 'connected' && apex.user" class="opacity-75">{{ t('panels.apexConnect.signedInAs', {name: apex.user.name}) }}</p>
        <template v-if="apex.status === 'banned'">
          <p v-if="apex.banReason" class="opacity-75">{{ t('panels.apexConnect.banReason', {reason: apex.banReason}) }}</p>
          <p class="opacity-75">{{ apex.banExpiresAt ? t('panels.apexConnect.bannedUntil', {date: formatTime(apex.banExpiresAt)}) : t('panels.apexConnect.bannedPermanent') }}</p>
        </template>
        <p v-if="apex.status === 'offline' && apex.retryAt" class="opacity-75">{{ t('panels.apexConnect.retryAt', {time: formatTime(apex.retryAt)}) }}</p>
        <p v-if="apex.status === 'connected'" class="opacity-50">{{ t('panels.apexConnect.comingSoon') }}</p>
      </div>
      <div v-else class="flex flex-col w-full justify-center items-center text-center">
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
.apex-dot {
  width: 0.6rem;
  height: 0.6rem;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--zyn-danger);
}

.apex-dot.connected {
  background: var(--zyn-success);
}

.apex-dot.connecting, .apex-dot.offline {
  background: var(--zyn-warning);
}
</style>