<script setup lang="ts">
import {computed, onMounted, onUnmounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {apiFetch, hasBackend} from "../../../assets/zyneon/scripts/api";
import {getAuthenticationStatus, useAuthenticationStatus} from "../../../assets/zyneon/scripts/types/auth";
import Card from "../desktopelements/Card.vue";
import Collapsable from "../desktopelements/Collapsable.vue";

const {t} = useI18n();
const auth = useAuthenticationStatus();
const versions = ref<{id: string; type: string}[]>([]);
const showSnapshots = ref(false);
const showHistorical = ref(false);
const filteredVersions = computed(() => versions.value.filter(version => version.type === "release" ||
    (version.type === "snapshot" ? showSnapshots.value : showHistorical.value)));
const minecraftVersion = ref("");
const loader = ref("VANILLA");
const loaders = ref<string[]>([]);
const loaderVersion = ref("");
const loading = ref(false);
const loadingLoaders = ref(false);
const error = ref("");
const status = ref({state: "IDLE", step: "", done: 0, total: 0});
const submitting = ref(false);
const minMemory = ref(1024);
const maxMemory = ref(4096);
const width = ref(0);
const height = ref(0);
const server = ref("");
const jvmArguments = ref("");
const gameArguments = ref("");
const busy = computed(() => submitting.value || ["WORKING", "RUNNING"].includes(status.value.state));
const ready = computed(() => !busy.value && !loading.value && !loadingLoaders.value && !!minecraftVersion.value &&
    (loader.value === "VANILLA" || loaders.value.length > 0));
let generation = 0;
let versionGeneration = 0;
let timer: ReturnType<typeof setInterval> | undefined;
let disposed = false;

async function request(path: string, init?: RequestInit) {
  const response = await apiFetch("/api/tools/minecraft/" + path, init);
  if (!response.ok) throw new Error(String(response.status));
  return response.json();
}

async function loadVersions() {
  const current = ++versionGeneration;
  loading.value = true;
  error.value = "";
  minecraftVersion.value = "";
  versions.value = [];
  try {
    const result = await request("versions?" + new URLSearchParams({loader: loader.value}));
    if (current === versionGeneration) versions.value = result;
  } catch {
    if (current === versionGeneration) error.value = "loadError";
  } finally {
    if (current === versionGeneration) loading.value = false;
  }
}

watch(loader, () => void loadVersions(), {flush: "sync"});
watch(filteredVersions, list => {
  if (!list.some(version => version.id === minecraftVersion.value)) {
    minecraftVersion.value = list[0]?.id || "";
  }
}, {flush: "sync"});

watch(minecraftVersion, async () => {
  const current = ++generation;
  loaders.value = [];
  loaderVersion.value = "";
  loadingLoaders.value = false;
  if (!minecraftVersion.value || loader.value === "VANILLA") return;
  loadingLoaders.value = true;
  try {
    const params = new URLSearchParams({minecraftVersion: minecraftVersion.value, loader: loader.value});
    const result = await request("loaders?" + params);
    if (current === generation) loaders.value = result;
  } catch {
    if (current === generation) error.value = "loadError";
  } finally {
    if (current === generation) loadingLoaders.value = false;
  }
}, {flush: "sync"});

async function refreshStatus() {
  try {
    const result = await request("status");
    if (!disposed && !submitting.value) status.value = result;
  } catch {
    if (!disposed) error.value = "requestError";
  }
}

function argumentsFrom(value: string) {
  return value.split(/\r?\n/).map(line => line.trim()).filter(Boolean);
}

async function run(launch: boolean) {
  error.value = "";
  if (![minMemory.value, maxMemory.value, width.value, height.value].every(value => Number.isInteger(value) && value >= 0)
      || (maxMemory.value > 0 && minMemory.value > maxMemory.value)) {
    error.value = "invalidSettings";
    return;
  }
  submitting.value = true;
  try {
    status.value = await request(launch ? "launch" : "install", {
      method: "POST",
      headers: {"Content-Type": "application/json"},
      body: JSON.stringify({
        minecraftVersion: minecraftVersion.value, loader: loader.value, loaderVersion: loaderVersion.value || null,
        minMemory: minMemory.value, maxMemory: maxMemory.value, width: width.value, height: height.value,
        server: server.value, jvmArguments: argumentsFrom(jvmArguments.value), gameArguments: argumentsFrom(gameArguments.value)
      })
    });
  } catch {
    error.value = "requestError";
  } finally {
    submitting.value = false;
  }
}

onMounted(() => {
  if (!hasBackend()) return;
  void getAuthenticationStatus(true);
  void loadVersions();
  void refreshStatus();
  timer = setInterval(() => void refreshStatus(), 1000);
});
onUnmounted(() => {
  disposed = true;
  generation++;
  versionGeneration++;
  if (timer) clearInterval(timer);
});
</script>

<template>
  <Card v-if="hasBackend()" border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col gap-3 p-4">
      <div class="flex gap-4 items-center">
        <i class="bi bi-controller flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"/>
        <span class="font-bold">{{ t('pages.tools.minecraft.title') }}</span>
      </div>
      <p>{{ t('pages.tools.minecraft.description') }}</p>
      <label class="flex flex-col gap-1">
        {{ t('pages.tools.minecraft.loader') }}
        <select v-model="loader" class="zyn-select w-full" :disabled="busy">
          <option value="VANILLA">Vanilla</option>
          <option value="FABRIC">Fabric</option>
          <option value="QUILT">Quilt</option>
          <option value="FORGE">Forge</option>
          <option value="NEOFORGE">NeoForge</option>
        </select>
      </label>
      <div class="flex flex-col gap-2">
        <label class="flex items-center justify-between gap-2">
          {{ t('pages.tools.minecraft.snapshots') }}
          <input v-model="showSnapshots" type="checkbox" class="zyn-switch" :disabled="busy">
        </label>
        <label class="flex items-center justify-between gap-2">
          {{ t('pages.tools.minecraft.historical') }}
          <input v-model="showHistorical" type="checkbox" class="zyn-switch" :disabled="busy">
        </label>
      </div>
      <label class="flex flex-col gap-1">
        {{ t('pages.tools.minecraft.version') }}
        <select v-model="minecraftVersion" class="zyn-select w-full" :disabled="busy || loading || !filteredVersions.length">
          <option v-for="version in filteredVersions" :key="version.id" :value="version.id">{{ version.id }} ({{ version.type }})</option>
        </select>
      </label>
      <p v-if="!loading && !filteredVersions.length">{{ t('pages.tools.minecraft.noVersions') }}</p>
      <button v-if="!versions.length && !loading" class="zyn-btn compact" @click="loadVersions">{{ t('pages.tools.minecraft.retry') }}</button>
      <label v-if="loader !== 'VANILLA'" class="flex flex-col gap-1">
        {{ t('pages.tools.minecraft.loaderVersion') }}
        <select v-model="loaderVersion" class="zyn-select w-full" :disabled="busy || loadingLoaders || !loaders.length">
          <option value="">{{ t('pages.tools.minecraft.recommended') }}</option>
          <option v-for="version in loaders" :key="version" :value="version">{{ version }}</option>
        </select>
      </label>
      <p v-if="loading || loadingLoaders">{{ t('pages.tools.minecraft.loading') }}</p>
      <p v-else-if="minecraftVersion && loader !== 'VANILLA' && !loaders.length">{{ t('pages.tools.minecraft.noLoaders') }}</p>
      <Collapsable>
        <template #header><strong>{{ t('pages.tools.minecraft.advanced') }}</strong></template>
        <template #content>
          <div class="flex flex-col gap-3 p-3">
            <p class="text-sm">{{ t('pages.tools.minecraft.defaults') }}</p>
            <div class="grid grid-cols-1 sm:grid-cols-2 gap-2">
              <label class="flex flex-col gap-1">{{ t('pages.tools.minecraft.minMemory') }}<input v-model.number="minMemory" type="number" min="0" class="zyn-btn darker w-full" :disabled="busy"></label>
              <label class="flex flex-col gap-1">{{ t('pages.tools.minecraft.maxMemory') }}<input v-model.number="maxMemory" type="number" min="0" class="zyn-btn darker w-full" :disabled="busy"></label>
              <label class="flex flex-col gap-1">{{ t('pages.tools.minecraft.width') }}<input v-model.number="width" type="number" min="0" class="zyn-btn darker w-full" :disabled="busy"></label>
              <label class="flex flex-col gap-1">{{ t('pages.tools.minecraft.height') }}<input v-model.number="height" type="number" min="0" class="zyn-btn darker w-full" :disabled="busy"></label>
            </div>
            <label class="flex flex-col gap-1">{{ t('pages.tools.minecraft.server') }}<input v-model="server" class="zyn-btn darker w-full" placeholder="host:25565" :disabled="busy"></label>
            <p class="text-sm">{{ t('pages.tools.minecraft.argumentsHint') }}</p>
            <label class="flex flex-col gap-1">{{ t('pages.tools.minecraft.jvmArguments') }}<textarea v-model="jvmArguments" rows="3" class="zyn-btn darker w-full" :disabled="busy"/></label>
            <label class="flex flex-col gap-1">{{ t('pages.tools.minecraft.gameArguments') }}<textarea v-model="gameArguments" rows="3" class="zyn-btn darker w-full" :disabled="busy"/></label>
          </div>
        </template>
      </Collapsable>
      <p>{{ t('pages.tools.minecraft.account', {name: auth.authenticated ? auth.active.username : t('pages.tools.minecraft.signIn')}) }}</p>
      <div class="flex flex-wrap gap-2">
        <button class="zyn-btn compact" :disabled="!ready" @click="run(false)"><i class="bi bi-download"/> {{ t('pages.tools.minecraft.install') }}</button>
        <button class="zyn-btn compact" :disabled="!ready" @click="run(true)"><i class="bi bi-play"/> {{ t('pages.tools.minecraft.launch') }}</button>
      </div>
      <div v-if="status.state !== 'IDLE'" role="status" class="flex flex-col gap-1">
        <span>{{ t('pages.tools.minecraft.states.' + status.state) }} {{ status.step }}</span>
        <progress v-if="status.total > 0" class="zyn-progress" :value="status.done" :max="status.total"/>
        <small v-if="status.total > 0">{{ status.done }} / {{ status.total }}</small>
      </div>
      <p v-if="error" role="alert" class="zyn-text-danger-alt">{{ t('pages.tools.minecraft.' + error) }}</p>
    </div>
  </Card>
</template>
