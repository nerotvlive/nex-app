<script setup lang="ts">
import {ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {IpcError} from "../../../../assets/zyneon/scripts/api";
import {addServer, listServers, moveServer, removeServer, updateServer, type ContentServer} from "../../../../assets/zyneon/scripts/content";
import JoinButton from "./JoinButton.vue";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
}>();

const {t} = useI18n();

/** The servers, `null` until they are loaded. */
const servers = ref<ContentServer[] | null>(null);
/** The position being edited, `-1` for a new server, `null` while nothing is edited. */
const editing = ref<number | null>(null);
/** The name in the form. */
const name = ref("");
/** The address in the form. */
const address = ref("");
/** The last error, `null` without one. */
const error = ref<string | null>(null);
/** `true` while a change is saved. */
const saving = ref(false);

/** Loads the server list. */
const load = async (): Promise<void> => {
  try {
    servers.value = await listServers(props.instance);
  } catch {
    error.value = t("pages.library.instance.content.loadError");
  }
};

/**
 * Opens the form.
 *
 * @param server the server to edit, `null` for a new one
 */
const edit = (server: ContentServer | null): void => {
  editing.value = server ? server.index : -1;
  name.value = server?.name ?? "";
  address.value = server?.address ?? "";
  error.value = null;
};

/**
 * Runs a change of the list and shows the list afterwards.
 *
 * @param change the change
 */
const run = async (change: () => Promise<ContentServer[]>): Promise<void> => {
  saving.value = true;
  error.value = null;
  try {
    servers.value = await change();
    editing.value = null;
  } catch (reason) {
    if (reason instanceof IpcError && reason.status === 409) {
      error.value = t("pages.library.instance.content.serversRunning");
    } else if (reason instanceof IpcError && reason.status === 400) {
      error.value = t("pages.library.instance.content.serverInvalid");
    } else {
      error.value = t("pages.library.instance.content.actionError");
    }
  } finally {
    saving.value = false;
  }
};

/** Saves the form. */
const save = (): void => {
  const index: number | null = editing.value;
  if (index === null) return;
  if (index < 0) {
    void run(() => addServer(props.instance, name.value, address.value));
  } else {
    void run(() => updateServer(props.instance, index, name.value, address.value));
  }
};

watch(() => props.instance, () => {
  servers.value = null;
  editing.value = null;
  error.value = null;
  void load();
}, {immediate: true});
</script>

<template>
  <div class="flex flex-col gap-2">
    <div class="flex flex-wrap items-center gap-2">
      <span class="text-xs opacity-50 grow">{{ t('pages.library.instance.content.serverCount', {count: servers?.length ?? 0}) }}</span>
      <button type="button" class="zyn-btn compact accent" :disabled="editing !== null" @click="edit(null)"><i class="bi bi-plus-lg"></i>{{ t('pages.library.instance.content.addServer') }}</button>
    </div>
    <p v-if="error" class="text-xs zyn-text-danger-alt" role="alert">{{ error }}</p>
    <form v-if="editing !== null" class="server-form zyn-ov-darker-200 zyn-br-md" @submit.prevent="save">
      <input v-model="name" class="zyn-input" maxlength="64" required :placeholder="t('pages.library.instance.content.serverName')">
      <input v-model="address" class="zyn-input" maxlength="255" required :placeholder="t('pages.library.instance.content.serverAddress')">
      <div class="flex gap-2 justify-end">
        <button type="button" class="zyn-btn compact darker" @click="editing = null">{{ t('pages.library.instance.content.cancel') }}</button>
        <button type="submit" class="zyn-btn compact accent" :disabled="saving"><i class="bi bi-check-lg"></i>{{ t('pages.library.instance.content.save') }}</button>
      </div>
    </form>
    <div v-if="!servers" class="flex justify-center p-6 opacity-50"><i class="bi bi-arrow-repeat text-xl"></i></div>
    <div v-else-if="servers.length === 0 && editing === null" class="flex flex-col items-center gap-2 p-6 text-center opacity-50">
      <i class="bi bi-server text-3xl"></i>
      <span>{{ t('pages.library.instance.content.empty.servers') }}</span>
    </div>
    <div v-else class="flex flex-col gap-1">
      <div v-for="server in servers" :key="server.index + server.address" class="server-row zyn-br-md">
        <div class="server-icon zyn-br-md">
          <img v-if="server.icon" :src="server.icon" alt="" draggable="false">
          <i v-else class="bi bi-server"></i>
        </div>
        <div class="flex flex-col grow min-w-0">
          <strong class="server-text">{{ server.name }}</strong>
          <span class="server-text server-address">{{ server.address }}</span>
        </div>
        <JoinButton :instance="instance" :server="server.address"/>
        <button type="button" class="zyn-btn compact transparent" :disabled="saving || server.index === 0" v-tooltip="t('pages.library.instance.content.moveUp')" @click="run(() => moveServer(instance, server.index, server.index - 1))"><i class="bi bi-chevron-up"></i></button>
        <button type="button" class="zyn-btn compact transparent" :disabled="saving || server.index === servers.length - 1" v-tooltip="t('pages.library.instance.content.moveDown')" @click="run(() => moveServer(instance, server.index, server.index + 1))"><i class="bi bi-chevron-down"></i></button>
        <button type="button" class="zyn-btn compact transparent" :disabled="saving" v-tooltip="t('pages.library.instance.content.editServer')" @click="edit(server)"><i class="bi bi-pencil"></i></button>
        <button type="button" class="zyn-btn compact transparent hover-danger" :disabled="saving" v-tooltip="t('pages.library.instance.content.delete')" @click="run(() => removeServer(instance, server.index))"><i class="bi bi-trash3"></i></button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.server-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.5rem;
  padding: 0.75rem;
}

.server-form > div {
  grid-column: 1 / -1;
}

.server-row:hover {
  background: var(--zyn-ov-brighter-200);
}

.server-row {
  background: var(--zyn-ov-brighter-100);
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.5rem 0.75rem;
}

.server-icon {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 2.5rem;
  height: 2.5rem;
  margin-right: 0.25rem;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
}

.server-icon img {
  width: 100%;
  height: 100%;
  image-rendering: pixelated;
}

.server-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.server-address {
  font-size: 0.75rem;
  opacity: 0.5;
}
</style>
