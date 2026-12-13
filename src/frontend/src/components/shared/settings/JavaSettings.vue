<script setup lang="ts">
import {onMounted, onUnmounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {hasBackend, IpcError, ipcInvoke} from "../../../assets/zyneon/scripts";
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

/** Returns the color class of the status dot in front of a runtime's status. */
function statusTone(row: RuntimeInfo) {
  if (row.state === "FAILED") return "failed";
  if (row.customPath && !row.customValid) return "warning";
  if (row.customValid || row.managedPath) return "ready";
  return "missing";
}

function path(row: RuntimeInfo) {
  if (row.customValid) {
    return row.customPath;
  }
  return row.managedPath;
}

function busy(row: RuntimeInfo) {
  return pending.value.has(key(row)) || row.state === "INSTALLING";
}

function key(row: RuntimeInfo) {
  return row.major + "-" + row.arch;
}

async function refresh() {
  if (!mounted || !hasBackend()) return;
  const request = ++revision;
  clearTimeout(timer);
  try {
    const rows = await ipcInvoke<RuntimeInfo[]>("java.list");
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
    await ipcInvoke("java." + action, {
      major: row.major,
      x64: row.x64,
      custom,
      replace: action === "install" && !!row.managedPath
    });
  } catch (failure) {
    if (failure instanceof IpcError && failure.status === 422) {
      errors.value[id] = "invalid";
    } else {
      errors.value[id] = error;
    }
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
      <div class="flex flex-col gap-2 p-4 settings">
        <div class="flex gap-4 items-center">
          <i class="bi bi-cup-hot flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.java.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.java.description') }}</p>

        <div v-if="unavailable" class="flex items-center justify-between gap-2 px-2 text-sm zyn-text-danger-alt" role="alert">
          <span>{{ t('pages.settings.java.error') }}</span>
          <button class="zyn-btn compact" @click="refresh">{{ t('pages.settings.java.retry') }}</button>
        </div>

        <div class="flex flex-col px-2 text-sm">
          <section v-for="row in runtimes" :key="key(row)" class="runtime flex flex-wrap items-center justify-between gap-x-4 gap-y-2 py-3">
            <div class="flex flex-col gap-1 grow min-w-0">
              <p class="flex items-center gap-2">
                <span class="text-base">{{ t('pages.settings.java.version', {major: row.major}) }}</span>
                <span class="arch zyn-br-sm">{{ row.arch }}</span>
              </p>
              <p class="flex items-center gap-2">
                <span class="dot" :class="statusTone(row)" aria-hidden="true"></span>
                <span class="opacity-50">{{ t(statusKey(row)) }}</span>
              </p>
              <button v-if="path(row)" type="button" class="runtime-path"
                      :disabled="pending.has(key(row))"
                      v-tooltip="t('pages.settings.java.openFolder')"
                      @click="change(row, 'folder', row.customValid)">
                <i class="bi bi-folder2"></i>
                <span>{{ path(row) }}</span>
              </button>
              <p v-if="row.customPath && !row.customValid" class="zyn-text-warning-alt">{{ t('pages.settings.java.fallback') }}</p>
              <p v-if="row.inUse" class="opacity-50">{{ t('pages.settings.java.inUse') }}</p>
              <p v-if="errors[key(row)] || row.state === 'FAILED'" class="zyn-text-danger-alt" role="alert">
                {{ t('pages.settings.java.' + (errors[key(row)] || 'failed'), {major: row.major, arch: row.arch}) }}
              </p>
            </div>

            <p v-if="row.state === 'INSTALLING'" class="flex items-center gap-2 opacity-50" role="status">
              <i class="bi bi-arrow-repeat spin"></i>
              <span>{{ t('pages.settings.java.installing') }}</span>
            </p>
            <fieldset v-else class="flex items-center gap-1"
                      :aria-label="t('pages.settings.java.version', {major: row.major})"
                      :disabled="busy(row)">
              <button v-if="!row.managedPath" class="zyn-btn compact" @click="change(row, 'install')">
                <i class="bi bi-download"></i>
                <span>{{ t('pages.settings.java.install') }}</span>
              </button>
              <template v-else>
                <button class="zyn-btn compact transparent" :disabled="row.inUse"
                        v-tooltip="t('pages.settings.java.reinstall')" :aria-label="t('pages.settings.java.reinstall')"
                        @click="change(row, 'install')">
                  <i class="bi bi-arrow-clockwise"></i>
                </button>
                <button class="zyn-btn compact transparent hover-danger" :disabled="row.inUse"
                        v-tooltip="t('pages.settings.java.remove')" :aria-label="t('pages.settings.java.remove')"
                        @click="change(row, 'remove')">
                  <i class="bi bi-trash"></i>
                </button>
              </template>
              <button class="zyn-btn compact transparent"
                      v-tooltip="t('pages.settings.java.choose')" :aria-label="t('pages.settings.java.choose')"
                      @click="change(row, 'choose')">
                <i class="bi bi-folder2-open"></i>
              </button>
              <button v-if="row.customPath" class="zyn-btn compact transparent"
                      v-tooltip="t('pages.settings.java.reset')" :aria-label="t('pages.settings.java.reset')"
                      @click="change(row, 'reset')">
                <i class="bi bi-arrow-counterclockwise"></i>
              </button>
            </fieldset>
          </section>
        </div>
      </div>
    </Card>
  </div>
</template>

<style scoped>
.runtime + .runtime {
  border-top: 1px solid var(--zyn-ov-brighter-200);
}

.arch {
  padding: 0 0.4rem;
  font-size: 0.75rem;
  background: var(--zyn-ov-brighter-200);
  opacity: 0.75;
}

.dot {
  width: 0.5rem;
  height: 0.5rem;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--zyn-ov-brighter-400);
}

.dot.ready {
  background: var(--zyn-success-alt);
}

.dot.warning {
  background: var(--zyn-warning-alt);
}

.dot.failed {
  background: var(--zyn-danger-alt);
}

.runtime-path {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  max-width: 100%;
  min-width: 0;
  text-align: start;
  font-size: 0.75rem;
  opacity: 0.5;
}

.runtime-path span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.runtime-path:enabled {
  cursor: pointer;
  transition: 0.15s ease all;
}

.runtime-path:enabled:hover {
  opacity: 0.8;
  text-decoration: underline;
}

fieldset {
  border: none;
  margin: 0;
  padding: 0;
  min-width: 0;
}

.spin {
  display: inline-block;
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .spin {
    animation: none;
  }
}
</style>
