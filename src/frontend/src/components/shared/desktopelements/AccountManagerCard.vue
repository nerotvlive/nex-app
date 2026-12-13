<script setup lang="ts">
import {computed, onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {
  type AccountInfo,
  getAuthenticationStatus,
  getLoginStatus,
  login,
  logout,
  requestAuthStatus,
  switchAccount,
  useAuthenticationStatus
} from "../../../assets/zyneon/scripts";
import Card from "./Card.vue";
import SkinFace from "./SkinFace.vue";
import AccountPrivacySettings from "../settings/AccountPrivacySettings.vue";

const props = withDefaults(defineProps<{
  /** Shows only the account list and buttons, without heading and description. */
  compact?: boolean
}>(), {
  compact: false
});

const { t } = useI18n();
const status = useAuthenticationStatus();
const accounts = computed<AccountInfo[]>(() => status.value.accounts ?? []);
const loggingIn = ref(false);
const busy = ref<string | null>(null);
const confirmRemove = ref<string | null>(null);
const error = ref<string | null>(null);

const run = async (uuid: string | null, action: () => Promise<unknown>) => {
  error.value = null;
  busy.value = uuid;
  try {
    await action();
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e);
  } finally {
    busy.value = null;
    await requestAuthStatus(true);
  }
}

const addAccount = async () => {
  if (loggingIn.value) return;
  loggingIn.value = true;
  error.value = null;
  try {
    const result = await login();
    if (result.state === 'ERROR') {
      error.value = result.message ?? t('pages.tools.accounts.failed');
    }
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e);
  } finally {
    loggingIn.value = false;
    await requestAuthStatus(true);
  }
}

const removeAccount = (uuid: string) => {
  if (confirmRemove.value !== uuid) {
    confirmRemove.value = uuid;
    return;
  }
  confirmRemove.value = null;
  run(uuid, () => logout(uuid));
}

const selectAccount = (account: AccountInfo) => {
  if (account.active || busy.value) return;
  confirmRemove.value = null;
  run(account.uuid, () => switchAccount(account.uuid));
}

onMounted(async () => {
  await getAuthenticationStatus(true);
  try {
    if ((await getLoginStatus()).state === 'RUNNING') {
      await addAccount();
    }
  } catch {
  }
})
</script>

<template>
  <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col" :class="compact ? 'p-2 gap-0' : 'p-4 gap-2'">
      <div class="flex gap-4 items-center" v-if="!compact">
        <i class="bi bi-person-circle flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
        <span class="font-bold">{{ t('pages.tools.accounts.title') }}</span>
      </div>
      <div class="p-2 flex flex-col gap-2">
        <span class="py-2 pb-1" v-if="!compact">{{ t('pages.tools.accounts.description') }}</span>
        <div class="flex flex-col gap-1">
          <div v-if="accounts.length === 0" class="opacity-50 text-sm pb-1 pl-1">
            {{ t('pages.tools.accounts.empty') }}
          </div>
          <div v-for="account in accounts" :key="account.uuid" class="account-row zyn-br-sm flex items-center gap-2 px-2 py-1" :class="{active: account.active, selectable: !account.active}" @click="selectAccount(account)">
            <SkinFace :uuid="account.uuid" :size="32" class="mx-0.75 zyn-br-xs"/>
            <div class="flex flex-col min-w-0 flex-1">
              <span class="truncate zyn-foreground-alt">{{ account.username }}</span>
              <span class="truncate text-xs opacity-50">{{ account.uuid }}</span>
            </div>
            <span v-if="account.loginRequired" class="badge zyn-br-sm text-xs px-1.5 py-0.5" v-tooltip="t('pages.tools.accounts.expired-hint')">
            {{ t('pages.tools.accounts.expired') }}
          </span>
            <span v-if="account.active" class="text-xs opacity-75">{{ t('pages.tools.accounts.active') }}</span>
            <i v-if="busy === account.uuid" class="bi bi-arrow-repeat icon-loader"/>
            <button v-else class="zyn-btn compact transparent" :class="{'remove-confirm': confirmRemove === account.uuid}" v-tooltip="t('pages.tools.accounts.remove')" @click.stop="removeAccount(account.uuid)" @mouseleave="confirmRemove === account.uuid && (confirmRemove = null)">
              <i class="bi" :class="confirmRemove === account.uuid ? 'bi-trash-fill' : 'bi-trash'"/>
              <span v-if="confirmRemove === account.uuid">{{ t('pages.tools.accounts.confirm') }}</span>
            </button>
          </div>
          <div v-if="error" class="text-sm error-text">{{ error }}</div>
        </div>
      </div>
      <div class="flex flex-wrap gap-2 mb-2 h-full flex-1 ml-2 items-end">
        <button @click="addAccount" class="zyn-btn compact" :disabled="loggingIn">
          <i class="bi" :class="loggingIn ? 'bi-arrow-repeat icon-loader' : 'bi-person-plus'"/>
          {{ loggingIn ? t('pages.tools.accounts.running') : t('pages.tools.accounts.add') }}
        </button>
      </div>
      <AccountPrivacySettings v-if="!compact" class="border-t mx-2"/>
    </div>
  </Card>
</template>

<style scoped>
.account-row {
  background: var(--zyn-ov-brighter-100);
  border: 1px solid transparent;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}

.account-row.selectable:hover {
  background: var(--zyn-ov-brighter-200);
  cursor: pointer;
}

.account-row.active {
  border-color: var(--zyn-accent-trans);
  background: var(--zyn-ov-brighter-200);
}

.badge {
  background: var(--zyn-danger-trans);
  color: var(--zyn-foreground-alt);
}

.remove-confirm {
  color: var(--zyn-danger-alt) !important;
}

.error-text {
  color: var(--zyn-danger-alt);
}
</style>
