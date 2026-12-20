<script setup lang="ts">
import {computed, reactive, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {IpcError} from "../../../assets/zyneon/scripts";
import {
  gameVersions,
  type GameVersion,
  instanceAbout,
  saveInstanceAbout,
  type InstanceChanges,
  loaderNames,
  loaderVersions,
  type LoaderVersions,
  type ModLoader,
  openInstanceFolder,
  updateInstance,
  useInstances,
  type ZyndexVersionType
} from "../../../assets/zyneon/scripts/instances";

const props = defineProps<{
  /** The id of the instance that is edited. */
  instance: string;
}>();

const emit = defineEmits<{
  /** The instance got a new id. */
  renamed: [id: string];
}>();

const {t, locale} = useI18n();
const {instances} = useInstances();

/** The instance, `undefined` while the list doesn't contain it. */
const selected = computed(() => instances.value.find(entry => entry.id === props.instance));

/** The mod loaders, in the order they are offered. */
const LOADERS: ModLoader[] = ["VANILLA", "FABRIC", "QUILT", "FORGE", "NEOFORGE"];

/** The release channels. */
const VERSION_TYPES: ZyndexVersionType[] = ["RELEASE", "BETA", "ALPHA"];


/** The key of the error shown below the cards, `null` without an error. */
const error = ref<string | null>(null);

/** The message of the backend for the last error, shown with it. */
const errorDetail = ref("");

/**
 * Text typed into a field and not saved yet, by field. The fields show it instead of the saved value, so a refresh of
 * the list (it reloads every few seconds) or the save of another field doesn't throw away what is being typed.
 */
const drafts = reactive<Record<string, string>>({});

/**
 * @param field the field
 * @param saved the saved value
 * @returns what the field shows: the text typed into it, the saved value otherwise
 */
function shown(field: string, saved: string | null | undefined): string {
  return drafts[field] ?? saved ?? "";
}

/**
 * Keeps the text typed into a field until it is saved.
 *
 * @param field the field
 * @param event the input event
 */
function keepDraft(field: string, event: Event) {
  drafts[field] = fieldValue(event);
}

/** Forgets the typed texts, the fields show the saved values again. */
function clearDrafts() {
  for (const field of Object.keys(drafts)) {
    delete drafts[field];
  }
}

/** The changes waiting to be saved; they are saved one after the other, a rename has to be done before the next. */
let queue: Promise<void> = Promise.resolve();

/** The id the next change is saved under, it follows renames before the view does. */
let editedId = props.instance;

/**
 * Saves after the changes before.
 *
 * @param task   saves the change
 * @param fields the fields whose typed text is saved by it, they show the saved value afterwards
 */
function enqueue(task: () => Promise<void>, fields: string[]) {
  const run = queue.then(task).finally(() => {
    for (const field of fields) {
      delete drafts[field];
    }
  });
  queue = run.catch(() => undefined);
  return run;
}

/** `true` if the instance may not be changed; only the switch that allows it again stays usable. */
const locked = computed(() => selected.value?.editable === false);

/** Counts failed saves; the form is drawn again then, so the fields show the saved values. */
const revision = ref(0);

/** The Minecraft versions the mod loader of the instance supports. */
const games = ref<GameVersion[]>([]);
const gamesFailed = ref(false);

/** The versions of the mod loader for the Minecraft version of the instance. */
const loaders = ref<LoaderVersions | null>(null);
const loadersFailed = ref(false);

/** `true` if the instance has a `nexAbout.md`; the description field edits that file then. */
const aboutFile = ref(false);

/** The text of the `nexAbout.md`, empty without one. */
const aboutText = ref("");

/** Checks whether the instance has a `nexAbout.md` and loads it. */
async function loadAbout() {
  const instance = selected.value;
  if (!instance) return;
  try {
    const about = await instanceAbout(instance.id);
    aboutFile.value = about.source === "file";
    aboutText.value = about.source === "file" ? about.markdown : "";
  } catch {
    aboutFile.value = false;
  }
}

watch(() => props.instance, () => void loadAbout(), {immediate: true});

watch(() => props.instance, id => {
  editedId = id;
  clearDrafts();
});

/** The text shown in the description field: the `nexAbout.md` if there is one, the description otherwise. */
const descriptionText = computed(() => aboutFile.value ? aboutText.value : selected.value?.description ?? "");

/** Saves the description field: into the `nexAbout.md` if there is one, into the metadata otherwise. */
async function saveDescription(event: Event) {
  if (!aboutFile.value) {
    saveText("description", event);
    return;
  }
  const value = fieldValue(event);
  if (!selected.value || value === aboutText.value) {
    delete drafts.description;
    return;
  }
  await enqueue(async () => {
    error.value = null;
    try {
      const about = await saveInstanceAbout(editedId, value);
      aboutText.value = about.source === "file" ? about.markdown : value;
    } catch (reason) {
      error.value = "pages.library.instance.edit.error";
      errorDetail.value = reason instanceof IpcError ? reason.message : "";
      clearDrafts();
      revision.value++;
    }
  }, ["description"]);
}

/** `true` to offer snapshots and other experimental versions of Minecraft as well. */
const showAllGames = ref(false);

/** The Minecraft versions offered: releases, the others too if wanted, and always the current one. */
const offeredGames = computed(() => {
  const current = selected.value?.minecraftVersion;
  return games.value.filter(game => showAllGames.value || game.type === "release" || game.id === current);
});

/** Loads the Minecraft versions of the mod loader. */
async function loadGames() {
  const instance = selected.value;
  if (!instance) return;
  try {
    games.value = await gameVersions(instance.loader);
    gamesFailed.value = false;
  } catch {
    games.value = [];
    gamesFailed.value = true;
  }
}

/** Loads the versions of the mod loader for the Minecraft version. */
async function loadLoaderVersions() {
  const instance = selected.value;
  if (!instance || instance.loader === "VANILLA") {
    loaders.value = null;
    return;
  }
  try {
    loaders.value = await loaderVersions(instance.loader, instance.minecraftVersion);
    loadersFailed.value = false;
  } catch {
    loaders.value = null;
    loadersFailed.value = true;
  }
}

watch(() => selected.value?.loader, () => void loadGames(), {immediate: true});
watch(() => [selected.value?.loader, selected.value?.minecraftVersion], () => void loadLoaderVersions(), {immediate: true});

watch(() => props.instance, () => {
  error.value = null;
});

/**
 * Saves changes of the metadata after the changes before. A rejected value shows an error and the fields show the
 * saved values again.
 *
 * @param changes the changes
 */
function save(changes: InstanceChanges) {
  if (!selected.value) return Promise.resolve();
  return enqueue(() => persist(changes), Object.keys(changes));
}

/**
 * Saves changes of the metadata now.
 *
 * @param changes the changes
 */
async function persist(changes: InstanceChanges) {
  const id = editedId;
  error.value = null;
  try {
    await updateInstance(id, changes, updated => {
      if (updated.id !== id) {
        editedId = updated.id;
        emit("renamed", updated.id);
      }
    });
  } catch (reason) {
    if (reason instanceof IpcError && reason.status === 409) {
      error.value = "pages.library.instance.edit.errorRunning";
      errorDetail.value = "";
    } else if (reason instanceof IpcError && reason.status === 403) {
      error.value = "pages.library.instance.edit.locked";
      errorDetail.value = "";
    } else {
      error.value = "pages.library.instance.edit.error";
      errorDetail.value = reason instanceof IpcError ? reason.message : "";
    }
    clearDrafts();
    revision.value++;
  }
}

/**
 * @param event an input or change event
 * @returns the value of its field
 */
function fieldValue(event: Event): string {
  return (event.target as HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement).value;
}

/**
 * Saves a text field. An empty optional text removes the value.
 *
 * @param field    the field
 * @param event    the change event of the input
 * @param required `true` if the field can't be empty; an empty value is not saved then
 */
function saveText(field: keyof InstanceChanges, event: Event, required = false) {
  const value = fieldValue(event).trim();
  const current = (selected.value as unknown as Record<string, unknown> | undefined)?.[field];
  if (value === (current ?? "") || (required && value === "")) {
    delete drafts[field];
    (event.target as HTMLInputElement | HTMLTextAreaElement).value = String(current ?? "");
    return;
  }
  void save({[field]: value === "" ? null : value} as InstanceChanges);
}

/**
 * Saves a list that is typed as comma separated text.
 *
 * @param field the field
 * @param event the change event of the input
 */
function saveList(field: "additionalTags", event: Event) {
  const values = fieldValue(event).split(",").map(value => value.trim()).filter(value => value !== "");
  void save({[field]: values});
}

/**
 * @param values a list
 * @returns the list as comma separated text
 */
function listText(values: string[] | null | undefined): string {
  return (values ?? []).join(", ");
}

/** Saves a new id. It renames the game directory, so it isn't saved while the instance runs. */
function saveId(event: Event) {
  const value = fieldValue(event).trim();
  if (!selected.value) return;
  if (value === "" || value === selected.value.id) {
    delete drafts.id;
    (event.target as HTMLInputElement).value = selected.value.id;
    return;
  }
  void save({id: value});
}

/** Saves a new mod loader, the loader version goes back to the recommended one. */
function saveLoader(event: Event) {
  void save({loader: fieldValue(event) as ModLoader});
}

/** @returns the date and time in the language of the app */
function formatDate(time: number) {
  return new Date(time).toLocaleString(locale.value, {dateStyle: "medium", timeStyle: "short"});
}

/** When the instance was last started, "never" if it never was. */
const lastPlayed = computed(() => {
  const time = selected.value?.lastPlayed;
  return time ? formatDate(time) : t("pages.library.instance.never");
});
</script>

<template>
  <div v-if="selected" :key="revision" class="p-4 flex flex-col gap-4 w-full">
    <p v-if="locked" class="px-3 py-2 text-sm zyn-br-md locked-notice" role="status">
      <i class="bi bi-lock"></i> {{ t('pages.library.instance.edit.locked') }}
    </p>
    <p v-if="error" class="px-3 py-2 text-sm zyn-foreground-alt zyn-bg-danger zyn-br-md" role="alert">
      {{ t(error) }}<span v-if="errorDetail"> ({{ errorDetail }})</span>
    </p>

    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4 settings">
        <div class="flex gap-4 items-center">
          <i class="bi bi-info-circle flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.library.instance.details') }}</span>
        </div>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex justify-between border-b py-2 gap-4">
            <span class="opacity-50">{{ t('pages.library.instance.created') }}</span>
            <span>{{ formatDate(selected.created) }}</span>
          </div>
          <div class="flex justify-between border-b py-2 gap-4">
            <span class="opacity-50">{{ t('pages.library.instance.lastPlayed') }}</span>
            <span>{{ lastPlayed }}</span>
          </div>
          <div class="flex justify-between border-b py-2 gap-4">
            <span class="opacity-50">{{ t('pages.library.instance.edit.installed') }}</span>
            <span>{{ selected.installedVersion ?? t('pages.library.instance.never') }}</span>
          </div>
          <div class="flex justify-between py-2 gap-4">
            <span class="opacity-50">{{ t('pages.library.instance.edit.directory') }}</span>
            <button class="directory-path" @click="openInstanceFolder(selected.id)">
              <i class="bi bi-folder2-open"></i>
              <span>{{ selected.directory }}</span>
            </button>
          </div>
        </div>
      </div>
    </Card>

    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-card-text flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.library.instance.edit.general.title') }}</span>
        </div>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.name.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.name.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input class="zyn-input compact shadowless w-64" maxlength="64" :value="shown('name', selected.name)" :disabled="locked" @input="keepDraft('name', $event)" @change="saveText('name', $event, true)">
            </div>
          </div>
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.id.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.id.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input class="zyn-input compact shadowless w-64" maxlength="64" pattern="[a-z0-9]+(-[a-z0-9]+)*" spellcheck="false" :value="shown('id', selected.id)" :disabled="locked" @input="keepDraft('id', $event)" @change="saveId">
            </div>
          </div>
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.version.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.version.description') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <input class="zyn-input compact shadowless w-40" maxlength="64" :value="shown('version', selected.version)" :disabled="locked" @input="keepDraft('version', $event)" @change="saveText('version', $event, true)">
              <select class="zyn-select" :value="selected.versionType" :disabled="locked" @change="save({versionType: fieldValue($event) as ZyndexVersionType})">
                <option v-for="type in VERSION_TYPES" :key="type" :value="type">{{ t('pages.library.instance.edit.versionTypes.' + type) }}</option>
              </select>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.summary.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.summary.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input class="zyn-input compact shadowless w-64" maxlength="256" :value="shown('summary', selected.summary)" :disabled="locked" @input="keepDraft('summary', $event)" @change="saveText('summary', $event)">
            </div>
          </div>
          <div class="flex flex-col py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.description.title') }}</span><br>
              <span v-if="aboutFile" class="opacity-75"><i class="bi bi-file-earmark-text"></i> {{ t('pages.library.instance.edit.description.file') }}</span>
              <span v-else class="opacity-50">{{ t('pages.library.instance.edit.description.description') }}</span>
            </p>
            <textarea class="zyn-input zyn-textarea w-full compact shadowless" rows="8" :maxlength="aboutFile ? 1048576 : 100000" :value="shown('description', descriptionText)" :disabled="locked" @input="keepDraft('description', $event)" @change="saveDescription"></textarea>
          </div>
        </div>
      </div>
    </Card>

    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-box-seam flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.library.instance.edit.game.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.library.instance.edit.game.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.loader') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <select class="zyn-select" :value="selected.loader" :disabled="locked" @change="saveLoader">
                <option v-for="loader in LOADERS" :key="loader" :value="loader">{{ loaderNames[loader] }}</option>
              </select>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.minecraftVersion') }}</span><br>
              <span v-if="gamesFailed" class="zyn-text-danger-alt">{{ t('pages.library.instance.edit.listError') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <label class="flex items-center gap-2">
                <span class="opacity-75">{{ t('pages.library.instance.creator.versions.experimental') }}</span>
                <input type="checkbox" class="zyn-switch" v-model="showAllGames">
              </label>
              <select class="zyn-select" :value="selected.minecraftVersion" :disabled="locked || games.length === 0" @change="save({minecraftVersion: fieldValue($event)})">
                <option v-if="!games.some(game => game.id === selected?.minecraftVersion)" :value="selected.minecraftVersion">{{ selected.minecraftVersion }}</option>
                <option v-for="game in offeredGames" :key="game.id" :value="game.id">{{ game.id }}</option>
              </select>
            </div>
          </div>
          <div v-if="selected.loader !== 'VANILLA'" class="flex flex-col lg:justify-between border-t lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.loaderVersion.title') }}</span><br>
              <span v-if="loadersFailed" class="zyn-text-danger-alt">{{ t('pages.library.instance.edit.listError') }}</span>
              <span v-else class="opacity-50">{{ t('pages.library.instance.edit.loaderVersion.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <select class="zyn-select" :value="selected.loaderVersion ?? ''" :disabled="locked" @change="save({loaderVersion: fieldValue($event) || null})">
                <option value="">{{ t('pages.library.instance.edit.loaderVersion.recommended', {version: loaders?.recommended ?? '?'}) }}</option>
                <option v-if="selected.loaderVersion && !loaders?.versions.includes(selected.loaderVersion)" :value="selected.loaderVersion">{{ selected.loaderVersion }}</option>
                <option v-for="version in loaders?.versions ?? []" :key="version" :value="version">{{ version }}</option>
              </select>
            </div>
          </div>
        </div>
      </div>
    </Card>

    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-people flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.library.instance.edit.publishing.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.library.instance.edit.publishing.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
            <p><span class="text-base">{{ t('pages.library.instance.edit.owner') }}</span></p>
            <input class="zyn-input compact shadowless w-64" maxlength="256" :value="shown('owner', selected.owner)" :disabled="locked" @input="keepDraft('owner', $event)" @change="saveText('owner', $event)">
          </div>
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.tags.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.listHint') }}</span>
            </p>
            <input class="zyn-input compact shadowless w-64" :value="shown('additionalTags', listText(selected.additionalTags))" :disabled="locked" @input="keepDraft('additionalTags', $event)" @change="saveList('additionalTags', $event)">
          </div>
          <div v-if="selected.origin !== 'local'" class="flex justify-between border-b py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.autoUpdate.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.autoUpdate.description') }}</span>
            </p>
            <input type="checkbox" class="zyn-switch" :checked="selected.autoUpdate" :disabled="locked" @change="save({autoUpdate: ($event.target as HTMLInputElement).checked})">
          </div>
          <div class="flex justify-between border-b py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.editable.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.editable.description') }}</span>
            </p>
            <input type="checkbox" class="zyn-switch" :checked="selected.editable" @change="save({editable: ($event.target as HTMLInputElement).checked})">
          </div>
          <div class="flex justify-between py-2 gap-2">
            <p>
              <span class="text-base">{{ t('pages.library.instance.edit.hidden.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.library.instance.edit.hidden.description') }}</span>
            </p>
            <input type="checkbox" class="zyn-switch" :checked="selected.hidden" :disabled="locked" @change="save({hidden: ($event.target as HTMLInputElement).checked})">
          </div>
        </div>
      </div>
    </Card>
  </div>
</template>

<style scoped>
.locked-notice {
  background: var(--zyn-ov-brighter-100);
}

.directory-path {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  min-width: 0;
  text-align: end;
  overflow-wrap: anywhere;
  cursor: pointer;
  transition: 0.15s ease all;
}

.directory-path:hover {
  text-decoration: underline;
}
</style>
