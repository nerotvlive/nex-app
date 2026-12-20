<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import InstanceSettings from "../settings/InstanceSettings.vue";
import {ContextMenu, type ContextMenuEntry, IpcError, vContextMenu} from "../../../assets/zyneon/scripts";
import {
  deleteInstance,
  launchInstance,
  type LaunchOptions,
  loaderNames,
  openInstanceFolder,
  refreshInstances,
  restartInstance,
  stopInstance,
  useInstances,
  useInstanceStates
} from "../../../assets/zyneon/scripts/instances";
import Badge from "../desktopelements/Badge.vue";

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
const view = ref("contents");
const confirmDelete = ref(false);
const deleting = ref(false);
const deleteFailed = ref(false);

const backgroundImage = computed(() => selected.value?.style?.backgroundUrl ?? null);
const iconImage = computed(() => selected.value?.style?.iconUrl ?? null);
const thumbnailImage = computed(() => selected.value?.style?.thumbnailUrl ?? null);
/** The icon of the header: the icon of the instance, its thumbnail if it has none, `null` without either. */
const viewIcon = computed(() => iconImage.value ?? thumbnailImage.value);

/** The background of the header as a CSS value, `none` without an image. */
const headerBackground = computed(() =>
    backgroundImage.value ? `url("${backgroundImage.value}")` : "var(--zyn-ov-darker-200)"
);

const busy = computed(() => starting.value || state.value === "PREPARING" || state.value === "RUNNING");

/** `true` while a game of the instance runs, the play button stops it then. */
const running = computed(() => state.value === "RUNNING");

/** `true` while the play button can't be used: the game is being installed or a start or stop is under way. */
const playDisabled = computed(() => starting.value || state.value === "PREPARING");

const playLabel = computed(() => {
  if (state.value === "RUNNING") {
    return t("pages.library.instance.running");
  }
  if (busy.value) {
    return t("pages.library.instance.preparing");
  }
  return t("pages.library.instance.play");
});

const playColor = computed(() => {
  if (state.value === "RUNNING") {
    return "zyn-bg-danger";
  }
  if (busy.value) {
    return "zyn-bg-warning";
  }
  return "zyn-bg-accent";
});

const playHoverColor = computed(() => {
  let color = "zyn-accent-alt";
  if (state.value === "RUNNING") {
    color = "zyn-danger-alt";
  } else if (busy.value) {
    color = "zyn-warning-alt";
  }
  return "var(--"+color+")"
});

const playBorder = computed(() => {
  if (state.value === "RUNNING") {
    return "1px solid var(--zyn-danger-alt)";
  }
  if (busy.value) {
    return "1px solid var(--zyn-warning-alt)";
  }
  return "1px solid var(--zyn-accent-alt)";
});

const playIcon = computed(() => {
  if (state.value === "RUNNING") {
    return "bi-controller";
  }
  if (busy.value) {
    return "bi-hourglass-split";
  }
  return "bi-rocket-takeoff";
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
  view.value = "contents";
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

/**
 * Runs a start, a restart or a stop and shows the outcome: a missing account opens the login, a conflict (the state
 * changed meanwhile) is ignored, anything else shows the launch error.
 *
 * @param action the call to the backend
 */
async function runAction(action: () => Promise<unknown>) {
  if (starting.value) return;
  starting.value = true;
  launchFailed.value = false;
  try {
    await action();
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

/** Checks the account, then installs what is missing and starts the game. */
function launch(options: LaunchOptions = {}) {
  const instance = selected.value;
  if (!instance) return;
  void runAction(() => launchInstance(instance.id, options));
}

/** Stops the running games and starts the instance again. */
function restart() {
  const instance = selected.value;
  if (!instance) return;
  void runAction(() => restartInstance(instance.id));
}

/** Stops all running games of the instance. */
function stop() {
  const instance = selected.value;
  if (!instance) return;
  void runAction(() => stopInstance(instance.id));
}

/** The play button: starts the instance, or stops it while it runs. */
function play() {
  if (playDisabled.value) return;
  if (running.value) {
    stop();
  } else {
    launch();
  }
}

/** The entries of the menu of the play button. */
const launchMenu = (): ContextMenuEntry[] => [
  {
    id: "again",
    labelKey: "pages.library.instance.launchMenu.again",
    icon: "bi bi-plus-square",
    visible: running.value,
    action: () => launch({again: true})
  },
  {
    id: "restart",
    labelKey: "pages.library.instance.launchMenu.restart",
    icon: "bi bi-arrow-clockwise",
    visible: running.value,
    action: restart
  },
  {separator: true},
  {
    id: "defaults",
    labelKey: "pages.library.instance.launchMenu.defaults",
    icon: "bi bi-sliders",
    action: () => launch({defaults: true, again: running.value})
  }
];

/** The entries of the play button in the right-click menu, none while the button is disabled. */
const playButtonMenu = (): ContextMenuEntry[] => playDisabled.value ? [] : launchMenu();

/**
 * Opens the menu of the play button below the arrow.
 *
 * @param event the click on the arrow
 */
function openLaunchMenu(event: MouseEvent) {
  if (playDisabled.value) return;
  const anchor = (event.currentTarget as HTMLElement).getBoundingClientRect();
  ContextMenu.openAt(anchor.left, anchor.bottom + 4, launchMenu());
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
  <div v-if="selected" class="flex flex-col w-full h-full overflow-hidden">
    <div class="library-header min-h-48 p-4 max-h-48 border-b relative flex">
      <div class="w-full flex flex-col">
        <div class="flex gap-1 justify-start items-start grow">
          <div class="icon w-12 h-12 shrink-0 zyn-br flex justify-center items-center text-3xl overflow-hidden">
            <i v-if="!viewIcon" class="bi bi-box opacity-50"></i>
            <img v-else :src="viewIcon" class="w-full h-full object-cover" alt="Instance icon">
          </div>
          <strong class="text-xl truncate p-2">{{ selected.name }}</strong>
        </div>
        <div class="flex gap-2 justify-start items-end opacity-85">
          <Badge background="var(--zyn-background)">
            Minecraft {{ selected.minecraftVersion }}
          </Badge>
          <Badge v-if="selected.loader !== 'VANILLA'" background="var(--zyn-background)">
            {{ loaderNames[selected.loader] }} {{ selected.loaderVersion }}
          </Badge>
          <Badge background="var(--zyn-background)">
            {{ selected.version }}
          </Badge>
        </div>
      </div>
      <div class="flex flex-col">
        <div class="flex gap-2 justify-end items-start grow">
          <button class="zyn-btn compact transparent disabled" disabled>
            <i class="bi bi-three-dots" />
          </button>
          <button class="zyn-btn compact transparent" v-tooltip="t('pages.library.instance.folder')" :aria-label="t('pages.library.instance.folder')" @click="openFolder">
            <i class="bi bi-folder2-open"></i>
          </button>
          <div class="zyn-segmented">
            <button :class="{active: view === 'contents'}" @click="view = 'contents'" v-tooltip="t('pages.library.instance.overview')">
              <i class="bi bi-grid"/>
            </button>
            <button :class="{active: view === 'logs'}" @click="view = 'logs'" v-tooltip="t('pages.library.instance.logs')">
              <i class="bi bi-terminal"/>
            </button>
            <button :class="{active: view === 'settings'}" @click="view = 'settings'" v-tooltip="t('pages.library.instance.settings')">
              <i class="bi bi-gear"/>
            </button>
          </div>
        </div>
        <div class="flex gap-2 justify-end items-end">
          <div class="zyn-playbutton whitespace-nowrap" v-context-menu="playButtonMenu">
            <button class="zyn-playbutton-left" :disabled="playDisabled" @click="play" :class="playColor">
              <i class="bi" :class="playIcon"></i>
              <span>{{ playLabel }}</span>
            </button>
            <button class="zyn-playbutton-right" :class="playColor" :disabled="playDisabled" :aria-label="t('pages.library.instance.launchMenu.more')" v-tooltip="t('pages.library.instance.launchMenu.more')" @click="openLaunchMenu">
              <i class="bi bi-chevron-down"></i>
            </button>
          </div>
        </div>
      </div>
    </div>


    <!--TODO revisit-->
      <p v-if="launchFailed || state === 'FAILED'" class="px-3 mt-4 mx-4 py-2 text-sm zyn-foreground-alt zyn-bg-danger zyn-br-md" role="alert">
        {{ t('pages.library.instance.launchError') }}
      </p>
      <p v-if="folderFailed" class="px-3 mt-4 mx-4 py-2 text-sm zyn-foreground-alt zyn-bg-danger zyn-br-md" role="alert">
        {{ t('pages.library.instance.folderError') }}
      </p>


    <!--OVERVIEW + CONTENTS-->
    <div class="library-contents library-segment h-full" v-if="view === 'contents'">
      <div class="flex flex-col gap-2 p-4 w-full h-full text-center justify-center items-center zyn-text-danger-alt text-6xl">
        <i class="bi bi-exclamation-triangle-fill"></i> W.I.P.
      </div>
    </div>

    <!--//LOGS-->
    <div class="library-logs library-segment h-full" v-if="view === 'logs'">
      <div class="flex flex-col gap-2 p-4 w-full h-full text-center justify-center items-center zyn-text-danger-alt text-6xl">
        <i class="bi bi-exclamation-triangle-fill"></i> W.I.P.
      </div>
    </div>

    <!--//SETTINGS-->
    <div class="library-settings library-segment" v-if="view === 'settings'">
      <div class="p-4 pb-0">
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
      </div>
      <InstanceSettings :instance="selected.id"/>
      <div class="flex items-center justify-end gap-2 p-4 pt-0">
        <p v-if="deleteFailed" class="text-sm zyn-text-danger-alt grow" role="alert">{{ t('pages.library.instance.deleteError') }}</p>
        <button class="zyn-btn compact hover-danger" :class="{danger: confirmDelete}" :disabled="deleting" @click="remove" @blur="confirmDelete = false">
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
.library-header {
  background: v-bind(headerBackground) center;
  background-size: cover;
  border-bottom-color: var(--zyn-border);
}

.library-segment {
  overflow-y: auto;
}

.zyn-playbutton {
  button {
    color: var(--zyn-foreground-alt);
    padding: 0.33rem;
    border: v-bind(playBorder);
    text-transform: uppercase;

    i {
      padding: 0 0.75rem;
      border-color: var(--zyn-foreground);
    }
    span {
      padding-right: 0.75rem;
    }

    &:hover {
      background: v-bind(playHoverColor);
      cursor: pointer;
    }

    &.zyn-playbutton-left {
      border-right: none;
      border-radius: var(--zyn-br-md) 0 0 var(--zyn-br-md);
    }

    &.zyn-playbutton-right {
      border-radius: 0 var(--zyn-br-md) var(--zyn-br-md) 0;
      border-left: none;
      padding-left: 0;

      i {
        padding-left: 1.08rem;
        border-left: 1px solid var(--zyn-foreground);
      }
    }
  }
}

.icon {
  background: var(--zyn-ov-brighter-200);
}
</style>
