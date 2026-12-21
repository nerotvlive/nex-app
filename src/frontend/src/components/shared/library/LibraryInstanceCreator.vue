<script setup lang="ts">
import {computed, onMounted, reactive, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {useRouter} from "vue-router";
import {openTab} from "../../../assets/zyneon/scripts/tabs";
import Card from "../desktopelements/Card.vue";
import {ipcInvoke} from "../../../assets/zyneon/scripts/api";
import {
  applyPickedImage,
  createInstance,
  gameVersions,
  type GameVersion,
  type InstanceChanges,
  type InstanceField,
  type InstanceImageKind,
  loaderNames,
  loaderVersions,
  type LoaderVersions,
  type LocalInstance,
  type ModLoader,
  pickInstanceImage,
  type PickedImage,
  refreshInstances,
  saveInstanceSetting,
  updateInstance,
  useInstanceSettings,
  type ZyndexVersionType
} from "../../../assets/zyneon/scripts/instances";

const props = withDefaults(
    defineProps<{
      modLoader?: ModLoader
      versionType?: "all" | "stable" | "experimental"
    }>(),
    {
      modLoader: "VANILLA",
      versionType: "stable"
    }
)

const emit = defineEmits<{
  created: [instance: LocalInstance];
  /** The user wants to import instead of creating. */
  import: [];
}>();

const router = useRouter();

/** Opens the discover page in the current tab. */
function discover() {
  void router.push(openTab("/discover").path);
}

const {t} = useI18n();

const loaders: ModLoader[] = ["VANILLA", "FABRIC", "FORGE", "NEOFORGE", "QUILT"];

/** The release channels of the instance version. */
const VERSION_TYPES: ZyndexVersionType[] = ["RELEASE", "BETA", "ALPHA"];

/** The pictures that can be chosen in the advanced part, the icon is chosen at the top. */
const EXTRA_IMAGES: InstanceImageKind[] = ["logo", "thumbnail", "background"];

const name = ref("");
const version = ref("");
const modloader = ref<ModLoader>(props.modLoader);
const versionType = ref(props.versionType);
const minecraftVersion = ref("");

/** The chosen loader version, empty for the recommended one. */
const loaderVersion = ref("");

const versions = ref<GameVersion[]>([]);
const loadingVersions = ref(false);
const versionsFailed = ref(false);
const creating = ref(false);
const createFailed = ref(false);

/** The versions of the mod loader for the chosen Minecraft version, `null` while loading or for Vanilla. */
const loaderList = ref<LoaderVersions | null>(null);
const loadingLoaders = ref(false);
const loadersFailed = ref(false);

/** `true` while the advanced options are shown. */
const advanced = ref(false);

/** The pictures chosen so far, by kind. */
const images = reactive<Partial<Record<InstanceImageKind, PickedImage>>>({});
const imageFailed = ref(false);

/** The owner a new instance gets without one: the active account, `Anonymous` if nobody is signed in. */
const defaultOwner = ref("Anonymous");

onMounted(async () => {
  try {
    const active = await ipcInvoke<{ username: string | null }>("auth.active");
    if (active.username) {
      defaultOwner.value = active.username;
    }
  } catch {
    defaultOwner.value = "Anonymous";
  }
});

/** The metadata of the advanced options, empty values are left out. */
const details = reactive({
  summary: "",
  description: "",
  owner: "",
  tags: "",
  versionType: "RELEASE" as ZyndexVersionType,
  editable: true,
  hidden: false
});

/** The game settings of the advanced options, `null` keeps the default of all instances. */
const game = reactive<{
  memory: number | null,
  fullscreen: boolean | null,
  width: number | null,
  height: number | null,
  jvmArguments: string,
  environmentArguments: string,
  minimizeOnStart: boolean | null,
  restoreOnExit: boolean | null
}>({
  memory: null,
  fullscreen: null,
  width: null,
  height: null,
  jvmArguments: "",
  environmentArguments: "",
  minimizeOnStart: null,
  restoreOnExit: null
});

/** The default settings of all instances, shown where the new instance keeps them. */
const defaults = useInstanceSettings(() => undefined);

/** The instance that was created but whose extra values couldn't all be saved, `null` otherwise. */
const created = ref<LocalInstance | null>(null);

/** Counts the version requests, so an old answer can't replace the list of a newer loader. */
let request = 0;

/** Counts the loader version requests, so an old answer can't replace a newer list. */
let loaderRequest = 0;

const filteredVersions = computed(() => {
  if (versionType.value === "stable") {
    return versions.value.filter(entry => entry.type === "release");
  }
  if (versionType.value === "experimental") {
    return versions.value.filter(entry => entry.type !== "release");
  }
  return versions.value;
});

const canCreate = computed(() => !creating.value && minecraftVersion.value !== "");

function formatShortDate(date: Date) {
  return date.getFullYear() + "." + (date.getMonth() + 1) + "." + date.getDate();
}

async function loadVersions() {
  const current = ++request;
  loadingVersions.value = true;
  versionsFailed.value = false;
  try {
    const result = await gameVersions(modloader.value);
    if (current !== request) return;
    versions.value = result;
  } catch {
    if (current !== request) return;
    versions.value = [];
    versionsFailed.value = true;
  } finally {
    if (current === request) {
      loadingVersions.value = false;
    }
  }
}

/** Loads the versions of the mod loader for the chosen Minecraft version. */
async function loadLoaderVersions() {
  const current = ++loaderRequest;
  loaderVersion.value = "";
  loaderList.value = null;
  loadersFailed.value = false;
  if (modloader.value === "VANILLA" || minecraftVersion.value === "") {
    loadingLoaders.value = false;
    return;
  }
  loadingLoaders.value = true;
  try {
    const result = await loaderVersions(modloader.value, minecraftVersion.value);
    if (current !== loaderRequest) return;
    loaderList.value = result;
  } catch {
    if (current !== loaderRequest) return;
    loadersFailed.value = true;
  } finally {
    if (current === loaderRequest) {
      loadingLoaders.value = false;
    }
  }
}

/** Keeps the chosen version if it is still in the list, otherwise picks the newest one. */
function selectFirstVersion() {
  const available = filteredVersions.value;
  if (available.some(entry => entry.id === minecraftVersion.value)) return;
  minecraftVersion.value = available[0]?.id ?? "";
}

/**
 * Lets the user choose a picture.
 *
 * @param kind the kind of picture
 */
async function pickImage(kind: InstanceImageKind) {
  imageFailed.value = false;
  try {
    const picked = await pickInstanceImage();
    if (picked) {
      images[kind] = picked;
    }
  } catch {
    imageFailed.value = true;
  }
}

/**
 * Forgets a chosen picture.
 *
 * @param kind the kind of picture
 */
function removeImage(kind: InstanceImageKind) {
  delete images[kind];
}

/**
 * @param text comma separated text
 * @returns the entries without blanks
 */
function list(text: string): string[] {
  return text.split(",").map(entry => entry.trim()).filter(entry => entry !== "");
}

/** @returns the metadata of the advanced options that differ from what a new instance gets anyway */
function detailChanges(): InstanceChanges {
  const changes: InstanceChanges = {};
  if (details.summary.trim()) changes.summary = details.summary.trim();
  if (details.description.trim()) changes.description = details.description;
  if (details.owner.trim()) changes.owner = details.owner.trim();
  if (list(details.tags).length > 0) changes.additionalTags = list(details.tags);
  if (details.versionType !== "RELEASE") changes.versionType = details.versionType;
  if (details.hidden) changes.hidden = true;
  return changes;
}

/** @returns the game settings of the advanced options that differ from the defaults */
function settingChanges(): [InstanceField, unknown][] {
  const changes: [InstanceField, unknown][] = [];
  const values = defaults.data.value?.defaults;
  const differs = (field: InstanceField, value: unknown) => value !== null && value !== "" && value !== values?.[field];
  for (const field of ["memory", "fullscreen", "width", "height", "minimizeOnStart", "restoreOnExit"] as const) {
    if (differs(field, game[field])) changes.push([field, game[field]]);
  }
  for (const field of ["jvmArguments", "environmentArguments"] as const) {
    if (differs(field, game[field].trim())) changes.push([field, game[field].trim()]);
  }
  return changes;
}

/**
 * Saves the extra values of a new instance: metadata, pictures, game settings and at last whether it may be edited.
 *
 * @param instance the new instance
 * @returns `true` if everything was saved
 */
async function saveExtras(instance: LocalInstance): Promise<boolean> {
  let complete = true;
  const changes = detailChanges();
  if (Object.keys(changes).length > 0) {
    await updateInstance(instance.id, changes).catch(() => {
      complete = false;
    });
  }
  for (const [kind, picked] of Object.entries(images) as [InstanceImageKind, PickedImage][]) {
    await applyPickedImage(instance.id, kind, picked.token).catch(() => {
      complete = false;
    });
  }
  for (const [field, value] of settingChanges()) {
    await saveInstanceSetting(instance.id, field, value).catch(() => {
      complete = false;
    });
  }
  if (!details.editable) {
    await updateInstance(instance.id, {editable: false}).catch(() => {
      complete = false;
    });
  }
  await refreshInstances();
  return complete;
}

async function create() {
  if (created.value) {
    emit("created", created.value);
    return;
  }
  if (!canCreate.value) return;
  creating.value = true;
  createFailed.value = false;
  try {
    const instance = await createInstance({
      name: name.value.trim() || t("pages.library.instance.creator.defaultName"),
      version: version.value.trim() || formatShortDate(new Date()),
      minecraftVersion: minecraftVersion.value,
      loader: modloader.value,
      loaderVersion: loaderVersion.value || undefined
    });
    if (await saveExtras(instance)) {
      emit("created", instance);
    } else {
      created.value = instance;
    }
  } catch {
    createFailed.value = true;
  } finally {
    creating.value = false;
  }
}

/**
 * @param event an input event
 * @returns the number typed, `null` for an empty field
 */
function numberValue(event: Event): number | null {
  const raw = (event.target as HTMLInputElement).value.trim();
  if (raw === "") return null;
  const number = Number(raw);
  return Number.isFinite(number) ? Math.round(number) : null;
}

/**
 * @param field a switch of the game settings
 * @returns its value, the default of all instances while it isn't changed
 */
function switchValue(field: "fullscreen" | "minimizeOnStart" | "restoreOnExit"): boolean {
  return game[field] ?? defaults.data.value?.defaults[field] ?? false;
}

watch(modloader, loadVersions, {immediate: true});
watch(filteredVersions, selectFirstVersion);
watch([modloader, minecraftVersion], loadLoaderVersions, {immediate: true});
</script>

<template>
  <div class="creator settings flex flex-col gap-3">
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex gap-4 p-4">
        <div class="flex flex-col gap-1 items-center shrink-0">
          <button class="icon w-24 h-24 zyn-br flex justify-center items-center text-3xl overflow-hidden"
                  v-tooltip="t('pages.library.instance.creator.iconChoose')"
                  :aria-label="t('pages.library.instance.creator.iconChoose')"
                  @click="pickImage('icon')">
            <img v-if="images.icon" :src="images.icon.preview" class="w-full h-full object-cover" alt="">
            <i v-else class="bi bi-image opacity-50"></i>
          </button>
          <button v-if="images.icon" class="zyn-btn compact transparent text-xs" @click="removeImage('icon')">
            <i class="bi bi-x-lg"></i>
            <span>{{ t('pages.library.instance.design.remove') }}</span>
          </button>
        </div>
        <div class="w-full flex flex-col gap-2">
          <div class="flex gap-2">
            <input class="zyn-input w-full h-fit" type="text" maxlength="64" v-model="name"
                   :aria-label="t('pages.library.instance.creator.name')"
                   :placeholder="t('pages.library.instance.creator.defaultName')">
            <input class="zyn-input w-full h-fit" type="text" maxlength="64" v-model="version"
                   :aria-label="t('pages.library.instance.creator.version')"
                   :placeholder="formatShortDate(new Date())">
          </div>
          <div class="flex flex-wrap gap-2">
            <div class="zyn-segmented">
              <button v-for="loader in loaders" :key="loader"
                      :class="{active: modloader === loader}"
                      @click="modloader = loader">
                {{ loaderNames[loader] }}
              </button>
            </div>
            <div class="zyn-segmented">
              <button :class="{active: versionType === 'all'}" @click="versionType = 'all'">
                {{ t('pages.library.instance.creator.versions.all') }}
              </button>
              <button :class="{active: versionType === 'stable'}" @click="versionType = 'stable'">
                {{ t('pages.library.instance.creator.versions.stable') }}
              </button>
              <button :class="{active: versionType === 'experimental'}" @click="versionType = 'experimental'">
                {{ t('pages.library.instance.creator.versions.experimental') }}
              </button>
            </div>
          </div>
          <div class="flex items-center gap-2">
            <label for="creator-minecraft-version" class="field-label text-sm opacity-50 whitespace-nowrap">
              {{ t('pages.library.instance.creator.minecraftVersion') }}
            </label>
            <select id="creator-minecraft-version" class="zyn-select grow" v-model="minecraftVersion"
                    :disabled="loadingVersions || filteredVersions.length === 0">
              <option v-if="loadingVersions" value="">{{ t('pages.library.instance.creator.loading') }}</option>
              <option v-else-if="filteredVersions.length === 0" value="">{{ t('pages.library.instance.creator.noVersions') }}</option>
              <option v-for="entry in filteredVersions" :key="entry.id" :value="entry.id">{{ entry.id }}</option>
            </select>
            <button v-if="versionsFailed" class="zyn-btn compact transparent"
                    v-tooltip="t('pages.library.instance.creator.retry')"
                    :aria-label="t('pages.library.instance.creator.retry')"
                    @click="loadVersions">
              <i class="bi bi-arrow-clockwise"></i>
            </button>
          </div>
          <div v-if="modloader !== 'VANILLA'" class="flex items-center gap-2">
            <label for="creator-loader-version" class="field-label text-sm opacity-50 whitespace-nowrap">
              {{ t('pages.library.instance.creator.loaderVersion') }}
            </label>
            <select id="creator-loader-version" class="zyn-select grow" v-model="loaderVersion"
                    :disabled="loadingLoaders || minecraftVersion === ''">
              <option value="">
                {{ loadingLoaders ? t('pages.library.instance.creator.loading') : t('pages.library.instance.edit.loaderVersion.recommended', {version: loaderList?.recommended ?? '?'}) }}
              </option>
              <option v-for="entry in loaderList?.versions ?? []" :key="entry" :value="entry">{{ entry }}</option>
            </select>
            <button v-if="loadersFailed" class="zyn-btn compact transparent"
                    v-tooltip="t('pages.library.instance.creator.retry')"
                    :aria-label="t('pages.library.instance.creator.retry')"
                    @click="loadLoaderVersions">
              <i class="bi bi-arrow-clockwise"></i>
            </button>
          </div>
        </div>
      </div>
    </Card>

    <button class="advanced-toggle zyn-btn compact transparent" :aria-expanded="advanced" @click="advanced = !advanced">
      <i class="bi" :class="advanced ? 'bi-chevron-down' : 'bi-chevron-right'"></i>
      <span>{{ t('pages.library.instance.creator.advanced') }}</span>
    </button>

    <div v-if="advanced" class="flex flex-col gap-3">
      <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
        <div class="flex flex-col gap-2 p-4">
          <div class="flex gap-4 items-center">
            <i class="bi bi-card-text flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
            <span class="font-bold grow">{{ t('pages.library.instance.edit.general.title') }}</span>
          </div>
          <div class="flex flex-col px-2 text-sm">
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.edit.summary.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.edit.summary.description') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input class="zyn-input compact shadowless w-64" maxlength="256" v-model="details.summary">
              </div>
            </div>
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.creator.channel') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.creator.channelDescription') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <select class="zyn-select" v-model="details.versionType">
                  <option v-for="type in VERSION_TYPES" :key="type" :value="type">{{ t('pages.library.instance.edit.versionTypes.' + type) }}</option>
                </select>
              </div>
            </div>
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.edit.owner') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.creator.ownerDescription') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input class="zyn-input compact shadowless w-64" maxlength="256" :placeholder="defaultOwner" v-model="details.owner">
              </div>
            </div>
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.edit.tags.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.edit.listHint') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input class="zyn-input compact shadowless w-64" v-model="details.tags">
              </div>
            </div>
            <div class="flex flex-col py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.edit.description.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.creator.descriptionHint') }}</span>
              </p>
              <textarea class="zyn-input zyn-textarea w-full compact shadowless" rows="5" maxlength="100000" v-model="details.description"></textarea>
            </div>
          </div>
        </div>
      </Card>

      <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
        <div class="flex flex-col gap-2 p-4">
          <div class="flex gap-4 items-center">
            <i class="bi bi-palette flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
            <span class="font-bold grow">{{ t('pages.library.instance.design.title') }}</span>
          </div>
          <div class="flex flex-col px-2 text-sm">
            <div v-for="(kind, index) in EXTRA_IMAGES" :key="kind" class="flex flex-col lg:justify-between lg:flex-row py-2 gap-2" :class="{'border-b': index < EXTRA_IMAGES.length - 1}">
              <div class="flex items-center gap-3 min-w-0">
                <div class="preview zyn-br-md shrink-0 flex justify-center items-center" :class="'preview-' + kind">
                  <img v-if="images[kind]" :src="images[kind]!.preview" alt="">
                  <i v-else class="bi bi-image opacity-50"></i>
                </div>
                <p class="min-w-0">
                  <span class="text-base">{{ t('pages.library.instance.design.kinds.' + kind + '.title') }}</span><br>
                  <span class="opacity-50">{{ t('pages.library.instance.design.kinds.' + kind + '.description') }}</span>
                </p>
              </div>
              <div class="flex items-center justify-center gap-2 shrink-0">
                <button v-if="images[kind]" class="zyn-btn compact hover-danger"
                        v-tooltip="t('pages.library.instance.design.remove')"
                        :aria-label="t('pages.library.instance.design.remove')"
                        @click="removeImage(kind)">
                  <i class="bi bi-x-lg"></i>
                </button>
                <button class="zyn-btn compact" @click="pickImage(kind)">
                  <i class="bi bi-folder2-open"></i>
                  <span>{{ t('pages.library.instance.design.choose') }}</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      </Card>

      <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
        <div class="flex flex-col gap-2 p-4">
          <div class="flex gap-4 items-center">
            <i class="bi bi-controller flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
            <span class="font-bold grow">{{ t('pages.library.instance.settingsTabs.game') }}</span>
          </div>
          <p class="px-2 pt-2">{{ t('pages.library.instance.creator.gameHint') }}</p>
          <div class="flex flex-col px-2 text-sm">
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.settings.java.arguments.memory.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.creator.memoryDescription') }}</span>
              </p>
              <div class="flex items-center justify-center gap-2">
                <input class="zyn-input compact shadowless w-24" type="number" min="512" max="65536" step="512"
                       :placeholder="String(defaults.data.value?.defaults.memory ?? '')"
                       :value="game.memory ?? ''" @change="game.memory = numberValue($event)">
                <span class="opacity-50">{{ t('pages.settings.java.arguments.memory.unit') }}</span>
              </div>
            </div>
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.settings.instance.window.fullscreen.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.settings.instance.window.fullscreen.description') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input type="checkbox" class="zyn-switch" :checked="switchValue('fullscreen')"
                       @change="game.fullscreen = ($event.target as HTMLInputElement).checked">
              </div>
            </div>
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.creator.windowSize') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.creator.windowSizeDescription') }}</span>
              </p>
              <div class="flex items-center justify-center gap-1">
                <input class="zyn-input compact shadowless w-18" type="number" min="0" max="16384" step="1" placeholder="854"
                       :aria-label="t('pages.settings.instance.window.width.title')"
                       :value="game.width ?? ''" @change="game.width = numberValue($event)">
                <span class="opacity-50">×</span>
                <input class="zyn-input compact shadowless w-18" type="number" min="0" max="16384" step="1" placeholder="480"
                       :aria-label="t('pages.settings.instance.window.height.title')"
                       :value="game.height ?? ''" @change="game.height = numberValue($event)">
              </div>
            </div>
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.settings.instance.startStopBehavior.minimize.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.settings.instance.startStopBehavior.minimize.description') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input type="checkbox" class="zyn-switch" :checked="switchValue('minimizeOnStart')"
                       @change="game.minimizeOnStart = ($event.target as HTMLInputElement).checked">
              </div>
            </div>
            <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.settings.instance.startStopBehavior.restore.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.settings.instance.startStopBehavior.restore.description') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input type="checkbox" class="zyn-switch" :checked="switchValue('restoreOnExit')"
                       @change="game.restoreOnExit = ($event.target as HTMLInputElement).checked">
              </div>
            </div>
            <div class="flex flex-col py-2 gap-2 border-b">
              <p>
                <span class="text-base">{{ t('pages.settings.java.arguments.jvmArgs.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.settings.java.arguments.jvmArgs.description') }}</span>
              </p>
              <textarea class="zyn-input zyn-textarea w-full compact shadowless" rows="2" maxlength="2048" spellcheck="false"
                        :placeholder="defaults.data.value?.defaults.jvmArguments ?? ''" v-model="game.jvmArguments"></textarea>
            </div>
            <div class="flex flex-col py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.settings.java.arguments.envArgs.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.settings.java.arguments.envArgs.description') }}</span>
              </p>
              <textarea class="zyn-input zyn-textarea w-full compact shadowless" rows="2" maxlength="2048" spellcheck="false"
                        :placeholder="defaults.data.value?.defaults.environmentArguments ?? ''" v-model="game.environmentArguments"></textarea>
            </div>
          </div>
        </div>
      </Card>

      <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
        <div class="flex flex-col gap-2 p-4">
          <div class="flex gap-4 items-center">
            <i class="bi bi-toggles flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
            <span class="font-bold grow">{{ t('pages.library.instance.creator.options') }}</span>
          </div>
          <div class="flex flex-col px-2 text-sm">
            <div class="flex justify-between border-b py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.edit.editable.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.edit.editable.description') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input type="checkbox" class="zyn-switch" v-model="details.editable">
              </div>
            </div>
            <div class="flex justify-between py-2 gap-2">
              <p>
                <span class="text-base">{{ t('pages.library.instance.edit.hidden.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.edit.hidden.description') }}</span>
              </p>
              <div class="flex items-center justify-center">
                <input type="checkbox" class="zyn-switch" v-model="details.hidden">
              </div>
            </div>
          </div>
        </div>
      </Card>
    </div>

    <p v-if="versionsFailed" class="px-1 text-sm zyn-text-danger-alt" role="alert">
      {{ t('pages.library.instance.creator.versionsError') }}
    </p>
    <p v-if="imageFailed" class="px-1 text-sm zyn-text-danger-alt" role="alert">
      {{ t('pages.library.instance.design.error') }}
    </p>
    <p v-if="createFailed" class="px-1 text-sm zyn-text-danger-alt" role="alert">
      {{ t('pages.library.instance.creator.error') }}
    </p>
    <p v-if="created" class="px-1 text-sm zyn-text-danger-alt" role="alert">
      {{ t('pages.library.instance.creator.partialError') }}
    </p>
    <div class="flex justify-between gap-2">
      <div class="flex gap-2">
        <button class="zyn-btn compact" @click="discover">
          <i class="bi bi-search"/>
          <span>{{ t("pages.discover.title") }}</span>
        </button>
        <button class="zyn-btn transparent compact" @click="emit('import')">
          <i class="bi bi-arrow-down-square"/>
          <span>{{ t("pages.library.instance.creator.import") }}</span>
        </button>
      </div>
      <button class="zyn-btn accent compact" :disabled="!created && !canCreate" @click="create">
        <i class="bi" :class="created ? 'bi-arrow-right' : 'bi-plus-lg'"/>
        <span>{{ created ? t("pages.library.instance.creator.open") : t("pages.library.instance.creator.create") }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.creator {
  width: 46rem;
  max-width: 100%;
}

.icon {
  background: var(--zyn-ov-brighter-200);
  cursor: pointer;
}

.field-label {
  min-width: 9rem;
}

.preview {
  width: 3rem;
  height: 3rem;
  overflow: hidden;
  background: var(--zyn-ov-brighter-200);
}

.preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.preview-logo img {
  object-fit: contain;
}

.preview-logo,
.preview-background {
  width: 5.25rem;
}

.advanced-toggle {
  align-self: flex-start;
}
</style>
