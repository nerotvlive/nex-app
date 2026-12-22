<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import {useAuthenticationStatus} from "../../../assets/zyneon/scripts";
import AccountManagerCard from "../desktopelements/AccountManagerCard.vue";
import SkinFace from "../desktopelements/SkinFace.vue";
import SetupHeading from "./SetupHeading.vue";

const {t} = useI18n();
const status = useAuthenticationStatus();

/** The account that plays, `null` before a login. */
const active = computed(() => status.value.authenticated ? status.value.active ?? null : null);

/** What an account is good for. */
const BENEFITS = [
  {icon: "bi-play-circle", key: "play"},
  {icon: "bi-person-bounding-box", key: "skins"},
  {icon: "bi-shield-check", key: "safe"}
];
</script>

<template>
  <div class="flex flex-col gap-6">
    <SetupHeading icon="bi-person-circle" :title="t('pages.setup.account.title')" :description="t('pages.setup.account.description')"/>
    <Transition name="account-hello" mode="out-in">
      <div v-if="active" :key="active.uuid ?? active.username ?? 'account'" class="hello zyn-br-md p-4 flex items-center gap-4">
        <SkinFace :uuid="active.uuid" :size="56" class="zyn-br-md hello-face"/>
        <div class="flex flex-col"><span class="text-xl font-bold">{{ t('pages.setup.account.hello', {name: active.username}) }}</span><span class="opacity-70">{{ t('pages.setup.account.ready') }}</span></div>
      </div>
      <div v-else class="benefits grid gap-2">
        <div v-for="(benefit, index) in BENEFITS" :key="benefit.key" class="benefit zyn-ov-darker-200 zyn-br-md p-3 flex items-center gap-3" :style="{'--index': index}">
          <i class="bi text-xl" :class="benefit.icon"></i>
          <span class="text-sm">{{ t('pages.setup.account.benefits.' + benefit.key) }}</span>
        </div>
      </div>
    </Transition>
    <AccountManagerCard compact/>
    <p class="text-sm opacity-50"><i class="bi bi-info-circle mr-1"></i>{{ t('pages.setup.account.later') }}</p>
  </div>
</template>

<style scoped>
.benefits {
  grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
}

.benefit {
  animation: benefit-in 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: calc(0.08s * var(--index) + 0.15s);
}

.benefit i {
  color: var(--zyn-accent-alt, var(--zyn-accent));
}

.hello {
  background: linear-gradient(120deg, var(--zyn-accent-trans), var(--zyn-ov-darker-200));
  border: 1px solid var(--zyn-accent-trans);
}

.hello-face {
  animation: hello-face 0.7s cubic-bezier(0.34, 1.56, 0.64, 1) both;
}

.account-hello-enter-active,
.account-hello-leave-active {
  transition: opacity 0.3s ease, transform 0.35s cubic-bezier(0.22, 1, 0.36, 1);
}

.account-hello-enter-from,
.account-hello-leave-to {
  opacity: 0;
  transform: translateY(0.75rem);
}

@keyframes benefit-in {
  from {
    opacity: 0;
    transform: translateY(0.75rem);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes hello-face {
  from {
    transform: scale(0.3) rotate(-20deg);
    opacity: 0;
  }
  to {
    transform: scale(1) rotate(0);
    opacity: 1;
  }
}
</style>
