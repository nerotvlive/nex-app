<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import InstanceSettings from "../settings/InstanceSettings.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {
  deleteInstance,
  launchInstance,
  loaderNames,
  openInstanceFolder,
  refreshInstances,
  useInstances,
  useInstanceStates
} from "../../../assets/zyneon/scripts/instances";

const props = withDefaults(
    defineProps<{
      instance?: string
    }>(),
    {
      instance: undefined
    }
)

const emit = defineEmits<{
  newInstance: [];
  seeInstances: [];
  deleted: [];
  loginRequired: [];
}>();

const {t, locale} = useI18n();
const {instances, loaded} = useInstances();
const {states, refresh} = useInstanceStates();

const selected = computed(() => instances.value.find(entry => entry.id === props.instance));
const state = computed(() => {
  if (!selected.value) {
    return undefined;
  }
  return states.value[selected.value.id];
});
const starting = ref(false);
const launchFailed = ref(false);
const folderFailed = ref(false);
const showSettings = ref(false);
const confirmDelete = ref(false);
const deleting = ref(false);
const deleteFailed = ref(false);

const busy = computed(() => starting.value || state.value === "PREPARING" || state.value === "RUNNING");

const playLabel = computed(() => {
  if (state.value === "RUNNING") {
    return t("pages.library.instance.running");
  }
  if (busy.value) {
    return t("pages.library.instance.preparing");
  }
  return t("pages.library.instance.play");
});

const playIcon = computed(() => {
  if (state.value === "RUNNING") {
    return "bi-controller";
  }
  if (busy.value) {
    return "bi-hourglass-split";
  }
  return "bi-play-fill";
});

/** The last start time changes when a game starts, so the details are loaded again. */
watch(state, (now, before) => {
  if (now !== before) {
    void refreshInstances();
  }
});

watch(() => props.instance, () => {
  launchFailed.value = false;
  folderFailed.value = false;
  showSettings.value = false;
  confirmDelete.value = false;
  deleteFailed.value = false;
});

const lastPlayed = computed(() => {
  const time = selected.value?.lastPlayed;
  if (!time) {
    return t("pages.library.instance.never");
  }
  return formatDate(time);
});

function formatDate(time: number) {
  return new Date(time).toLocaleString(locale.value, {dateStyle: "medium", timeStyle: "short"});
}

/** Checks the account, then installs what is missing and starts the game. */
async function play() {
  const instance = selected.value;
  if (!instance || busy.value) return;
  starting.value = true;
  launchFailed.value = false;
  try {
    await launchInstance(instance.id);
  } catch (reason) {
    if (reason instanceof IpcError && reason.status === 401) {
      emit("loginRequired");
    } else if (!(reason instanceof IpcError && reason.status === 409)) {
      launchFailed.value = true;
    }
  } finally {
    starting.value = false;
    await refresh();
  }
}

async function openFolder() {
  const instance = selected.value;
  if (!instance) return;
  folderFailed.value = false;
  try {
    await openInstanceFolder(instance.id);
  } catch {
    folderFailed.value = true;
  }
}

/** The first click asks for confirmation, the second one deletes the instance. */
async function remove() {
  const instance = selected.value;
  if (!instance || deleting.value) return;
  if (!confirmDelete.value) {
    confirmDelete.value = true;
    return;
  }
  deleting.value = true;
  deleteFailed.value = false;
  try {
    await deleteInstance(instance.id);
    emit("deleted");
  } catch {
    deleteFailed.value = true;
  } finally {
    deleting.value = false;
    confirmDelete.value = false;
  }
}
</script>

<template>
  <div v-if="selected" class="flex flex-col w-full">
    <div class="p-4 pb-0">
      <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
        <div class="flex flex-wrap items-center gap-4 p-4">
          <div class="icon w-20 h-20 shrink-0 zyn-br flex justify-center items-center text-3xl">
            <i class="bi bi-box opacity-50"></i>
          </div>
          <div class="flex flex-col gap-1 grow min-w-0">
            <strong class="text-xl truncate">{{ selected.name }}</strong>
            <span class="opacity-50">
              {{ t('pages.library.instance.summary', {version: selected.version, minecraft: selected.minecraftVersion, loader: loaderNames[selected.loader]}) }}
            </span>
          </div>
          <div class="flex items-center gap-1">
            <button class="zyn-btn compact transparent"
                    :title="t('pages.library.instance.folder')" :aria-label="t('pages.library.instance.folder')"
                    @click="openFolder">
              <i class="bi bi-folder2-open"></i>
            </button>
            <button class="zyn-btn compact transparent" :class="{darker: showSettings}"
                    :title="t('pages.library.instance.settings')" :aria-label="t('pages.library.instance.settings')"
                    @click="showSettings = !showSettings">
              <i class="bi bi-gear"></i>
            </button>
            <button class="zyn-btn compact accent" :disabled="busy" @click="play">
              <i class="bi" :class="playIcon"></i>
              <span>{{ playLabel }}</span>
            </button>
          </div>
        </div>
      </Card>
      <p v-if="launchFailed || state === 'FAILED'" class="px-1 pt-2 text-sm zyn-text-danger-alt" role="alert">
        {{ t('pages.library.instance.launchError') }}
      </p>
      <p v-if="folderFailed" class="px-1 pt-2 text-sm zyn-text-danger-alt" role="alert">
        {{ t('pages.library.instance.folderError') }}
      </p>
    </div>

    <InstanceSettings v-if="showSettings" :instance="selected.id"/>

    <div v-else class="p-4 flex flex-col gap-4">
      <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
        <div class="flex flex-col gap-2 p-4 settings">
          <div class="flex gap-4 items-center">
            <i class="bi bi-info-circle flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
            <span class="font-bold grow">{{ t('pages.library.instance.details') }}</span>
          </div>
          <div class="flex flex-col px-2 text-sm">
            <div class="flex justify-between border-b py-2">
              <span class="opacity-50">{{ t('pages.library.instance.minecraftVersion') }}</span>
              <span>{{ selected.minecraftVersion }}</span>
            </div>
            <div class="flex justify-between border-b py-2">
              <span class="opacity-50">{{ t('pages.library.instance.loader') }}</span>
              <span>{{ loaderNames[selected.loader] }} {{ selected.loaderVersion ?? '' }}</span>
            </div>
            <div class="flex justify-between border-b py-2">
              <span class="opacity-50">{{ t('pages.library.instance.created') }}</span>
              <span>{{ formatDate(selected.created) }}</span>
            </div>
            <div class="flex justify-between py-2">
              <span class="opacity-50">{{ t('pages.library.instance.lastPlayed') }}</span>
              <span>{{ lastPlayed }}</span>
            </div>
          </div>
        </div>
      </Card>

      <div class="flex items-center justify-end gap-2">
        <p v-if="deleteFailed" class="text-sm zyn-text-danger-alt grow" role="alert">{{ t('pages.library.instance.deleteError') }}</p>
        <button class="zyn-btn compact hover-danger" :class="{danger: confirmDelete}" :disabled="deleting"
                @click="remove" @blur="confirmDelete = false">
          <i class="bi bi-trash"></i>
          <span v-if="confirmDelete">{{ t('pages.library.instance.confirmDelete') }}</span>
          <span v-else>{{ t('pages.library.instance.delete') }}</span>
        </button>
      </div>
    </div>
  </div>

  <div v-else-if="loaded" class="flex flex-col justify-center items-center h-full p-4 text-center">
    <strong>{{ t("pages.library.instance.noInstance.title") }}</strong>
    <p>{{ t("pages.library.instance.noInstance.description") }}</p>
    <br>
    <div class="flex gap-2">
      <button class="zyn-btn accent" @click="emit('newInstance')">
        <i class="bi bi-plus-lg mr-1"/>
        <span>{{ t("pages.library.menu.add") }}</span>
      </button>
      <button class="zyn-btn" @click="emit('seeInstances')">
        <i class="bi bi-list-ul mr-1"/>
        <span>{{ t("pages.library.instance.noInstance.list") }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.icon {
  background: var(--zyn-ov-brighter-200);
}
</style>
