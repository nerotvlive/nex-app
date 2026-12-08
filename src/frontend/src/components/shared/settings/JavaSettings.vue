<script setup lang="ts">
import {onMounted, onUnmounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {apiFetch, hasBackend} from "../../../assets/zyneon/scripts";
import Card from "../desktopelements/Card.vue";
import JavaArgsSettings from "./JavaArgsSettings.vue";

interface RuntimeInfo {
  major: number;
  arch: string;
  x64: boolean;
  managedPath: string | null;
  customPath: string | null;
  customValid: boolean;
  inUse: boolean;
  state: "IDLE" | "INSTALLING" | "FAILED";
}

const {t} = useI18n();
const runtimes = ref<RuntimeInfo[]>([]);
const pending = ref(new Set<string>());
const errors = ref<Record<string, string>>({});
const unavailable = ref(false);
let revision = 0;
let timer: ReturnType<typeof setTimeout>;
let mounted = false;

function statusKey(row: RuntimeInfo) {
  if (row.customValid) return "pages.settings.java.custom";
  if (row.managedPath) return "pages.settings.java.installed";
  return "pages.settings.java.missing";
}

function key(row: RuntimeInfo) {
  return row.major + "-" + row.arch;
}

async function refresh() {
  if (!mounted || !hasBackend()) return;
  const request = ++revision;
  clearTimeout(timer);
  try {
    const response = await apiFetch("/api/java");
    if (!response.ok) throw new Error();
    const rows: RuntimeInfo[] = await response.json();
    // A newer refresh started in the meantime
    if (request !== revision) return;
    runtimes.value = rows;
    unavailable.value = false;
    if (rows.some(row => row.inUse || row.state !== "IDLE")) {
      timer = setTimeout(refresh, 1000);
    }
  } catch {
    if (request === revision) {
      unavailable.value = true;
    }
  }
}

async function change(row: RuntimeInfo, action: "install" | "remove" | "choose" | "reset" | "folder", custom = false) {
  const id = key(row);
  if (pending.value.has(id)) return;
  pending.value.add(id);
  delete errors.value[id];
  let error = "error";
  if (action === "folder") {
    error = "folderError";
  }
  try {
    const params = new URLSearchParams({x64: String(row.x64)});
    if (custom) {
      params.set("custom", "true");
    }
    if (action === "install" && row.managedPath) {
      params.set("replace", "true");
    }
    const response = await apiFetch("/api/java/" + row.major + "/" + action + "?" + params, {method: "POST"});
    if (response.status === 422) {
      errors.value[id] = "invalid";
    } else if (!response.ok) {
      errors.value[id] = error;
    }
  } catch {
    errors.value[id] = error;
  } finally {
    await refresh();
    pending.value.delete(id);
  }
}

onMounted(() => {
  mounted = true;
  void refresh();
  window.addEventListener("focus", refresh);
});
onUnmounted(() => {
  mounted = false;
  revision++;
  clearTimeout(timer);
  window.removeEventListener("focus", refresh);
});
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <JavaArgsSettings/>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="settings flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-cup-hot flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.java.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.java.description') }}</p>
        <div v-if="unavailable" class="flex items-center gap-2 px-2" role="alert">
          {{ t('pages.settings.java.error') }}
          <button class="zyn-btn compact" @click="refresh">{{ t('pages.settings.java.retry') }}</button>
        </div>
        <section v-for="row in runtimes" :key="key(row)" class="runtime mx-2 py-3 flex flex-wrap items-center gap-3">
          <div class="grow min-w-0">
            <h3 class="font-bold">{{ t('pages.settings.java.version', {major: row.major}) }} <small class="opacity-50">{{ row.arch }}</small></h3>
            <p class="text-sm">{{ t(statusKey(row)) }}</p>
            <button v-if="row.customValid || row.managedPath" type="button" class="runtime-path" :disabled="pending.has(key(row))" :title="t('pages.settings.java.openFolder')" @click="change(row, 'folder', row.customValid)">
              {{ row.customValid ? row.customPath : row.managedPath }}
            </button>
            <p v-if="row.customPath && !row.customValid" class="text-sm zyn-text-warning-alt">{{ t('pages.settings.java.fallback') }}</p>
            <p v-if="row.inUse" class="text-sm">{{ t('pages.settings.java.inUse') }}</p>
            <p v-if="row.state === 'INSTALLING'" role="status">{{ t('pages.settings.java.installing') }}</p>
            <p v-if="errors[key(row)] || row.state === 'FAILED'" class="text-sm zyn-text-danger-alt" role="alert">
              {{ t('pages.settings.java.' + (errors[key(row)] || 'failed'), {major: row.major, arch: row.arch}) }}
            </p>
          </div>
          <fieldset class="flex flex-wrap gap-2" :aria-label="t('pages.settings.java.version', {major: row.major})" :disabled="pending.has(key(row)) || row.state === 'INSTALLING'">
            <button class="zyn-btn compact" :disabled="row.inUse" @click="change(row, 'install')">
              <i :class="row.managedPath ? 'bi bi-arrow-clockwise' : 'bi bi-download'"/>
              {{ t(row.managedPath ? 'pages.settings.java.reinstall' : 'pages.settings.java.install') }}
            </button>
            <button v-if="row.managedPath" class="zyn-btn compact" :disabled="row.inUse" @click="change(row, 'remove')">
              <i class="bi bi-trash"/> {{ t('pages.settings.java.remove') }}
            </button>
            <button class="zyn-btn compact" @click="change(row, 'choose')">
              <i class="bi bi-folder2-open"/> {{ t('pages.settings.java.choose') }}
            </button>
            <button v-if="row.customPath" class="zyn-btn compact" @click="change(row, 'reset')">{{ t('pages.settings.java.reset') }}</button>
          </fieldset>
        </section>
      </div>
    </Card>
  </div>
</template>

<style scoped>
.runtime + .runtime {
  border-top: 1px solid var(--zyn-ov-brighter-200);
}

.runtime-path {
  display: block;
  max-width: 100%;
  text-align: start;
  overflow-wrap: anywhere;
  font-size: 0.8rem;
  opacity: 0.5;
}

.runtime-path:enabled {
  cursor: pointer;
  transition: 0.15s ease all;
}

.runtime-path:enabled:hover {
  opacity: 0.8;
}
</style>
