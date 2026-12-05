<script setup lang="ts">
import {onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {getApiStatus, logoutAll} from "../../../assets/zyneon/scripts";

const { t } = useI18n();
const isApp = getApiStatus().version.build !== "web-static";

const bridge = window as unknown as {
  accountSettings?: () => Promise<unknown>;
  setRememberAccounts?: (remember: boolean) => Promise<unknown>;
};
const rememberAvailable = ref(false);
const remember = ref(true);
onMounted(async () => {
  if (typeof bridge.accountSettings !== "function") return;
  try {
    const settings = await bridge.accountSettings() as {rememberAvailable?: boolean, remember?: boolean} | null;
    rememberAvailable.value = settings?.rememberAvailable === true;
    remember.value = settings?.remember !== false;
  } catch {
    rememberAvailable.value = false;
  }
});
const setRemember = (value: boolean) => {
  remember.value = value;
  void bridge.setRememberAccounts?.(value);
};

// signing out needs a second click, the button shows the result for a few seconds
const logoutState = ref<"idle" | "confirm" | "done" | "failed">("idle");
const signOutAll = async () => {
  if (logoutState.value !== "confirm") {
    logoutState.value = "confirm";
    return;
  }
  try {
    await logoutAll();
    logoutState.value = "done";
  } catch {
    logoutState.value = "failed";
  }
  setTimeout(() => logoutState.value = "idle", 4000);
};
</script>

<template>
  <div class="flex flex-col text-sm">
    <div class="flex flex-col lg:justify-between lg:flex-row gap-2 border-b py-2">
      <p>
        <span class="text-base">{{ t('pages.settings.general.privacy.rememberAccounts.title') }}</span><br>
        <span class="opacity-50">{{ t('pages.settings.general.privacy.rememberAccounts.description') }}</span>
      </p>
      <div class="flex items-center justify-center">
        <input type="checkbox" class="zyn-switch" :checked="remember" :disabled="!rememberAvailable" @change="setRemember(($event.target as HTMLInputElement).checked)">
      </div>
    </div>
    <div class="flex flex-col lg:justify-between lg:flex-row gap-2 py-2">
      <p>
        <span class="text-base">{{ t('pages.settings.general.privacy.signOutAll.title') }}</span><br>
        <span class="opacity-50">{{ t('pages.settings.general.privacy.signOutAll.description') }}</span>
      </p>
      <div class="flex items-center justify-center">
        <button type="button" class="zyn-btn compact" :class="logoutState === 'confirm' ? 'danger' : ''" :disabled="!isApp" @click="signOutAll" @mouseleave="logoutState = logoutState === 'confirm' ? 'idle' : logoutState">
          <i class="bi" :class="logoutState === 'done' ? 'bi-check-lg' : 'bi-box-arrow-right'"></i>
          <span>{{ t('pages.settings.general.privacy.signOutAll.' + logoutState) }}</span>
        </button>
      </div>
    </div>
  </div>
</template>
