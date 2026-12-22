<script setup lang="ts">
import {computed, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../components/shared/desktopelements/Card.vue";
import ModalDialog from "../components/shared/desktopelements/ModalDialog.vue";
import {IpcError} from "../assets/zyneon/scripts";
import {openExternal} from "../assets/zyneon/scripts";
import {useInstances, type LocalInstance} from "../assets/zyneon/scripts/instances";
import type {NexProjectVersion} from "../assets/zyneon/scripts";
import {
  addZyndexVersion,
  connectZyndexRepository,
  disconnectZyndexRepository,
  discardZyndexDraft,
  openZyndexDraft,
  pendingCount,
  publishZyndexDraft,
  removeZyndexProject,
  removeZyndexVersion,
  saveZyndexProject,
  setZyndexIndex,
  setZyndexToken,
  splitList,
  zyndexRepositories,
  type ZyndexDraftState,
  type ZyndexProject,
  type ZyndexRepository,
  type ZyndexRepositoryRequest,
  type ZyndexVersionRequest,
} from "../assets/zyneon/scripts/zyndexManager";

const {t, d} = useI18n();
const {instances} = useInstances();

/** The environments a project can have. */
const ENVIRONMENTS: readonly string[] = ["CLIENT_ONLY", "CLIENT_AND_SERVER", "CLIENT_AND_SERVER_OPTIONAL", "CLIENT_OPTIONAL_AND_SERVER", "SERVER_ONLY", "UNKNOWN"];
/** The channels with the lists of versions. */
const CHANNELS: readonly { id: "release" | "beta" | "alpha"; list: "versions" | "betaVersions" | "alphaVersions" }[] = [
  {id: "release", list: "versions"}, {id: "beta", list: "betaVersions"}, {id: "alpha", list: "alphaVersions"}];
/** The pictures of a style. */
const PICTURES: readonly ("iconUrl" | "logoUrl" | "thumbnailUrl" | "backgroundUrl")[] = ["iconUrl", "logoUrl", "thumbnailUrl", "backgroundUrl"];

/** The repositories, `null` while they load. */
const repositories = ref<ZyndexRepository[] | null>(null);
/** The chosen repository, empty without one. */
const selectedRepository = ref("");
/** The index of the chosen repository, `null` while it loads or if it failed. */
const draft = ref<ZyndexDraftState | null>(null);
/** The chosen project, empty for the index values. */
const selectedProject = ref("");
/** `true` while the backend works. */
const busy = ref(false);
/** What happened last, `null` before anything. */
const message = ref<{ text: string; error: boolean } | null>(null);
/** The commit message of the next publish. */
const commitMessage = ref("");

/** The form of the project, a copy the user edits. */
const projectForm = ref<{ title: string; slug: string; summary: string; description: string; owner: string; contributors: string; tags: string; legacyIds: string; environment: string; hidden: boolean; style: Record<string, string> } | null>(null);
/** The form of the index values. */
const indexForm = ref<{ id: string; title: string; owner: string }>({id: "", title: "", owner: ""});

/** The dialog that is open. */
const dialog = ref<"repository" | "token" | "version" | "removeRepository" | "removeProject" | "removeVersion" | null>(null);
/** The form of a new repository. */
const repositoryForm = ref<ZyndexRepositoryRequest>({owner: "", repo: "", branch: "", folder: "zyndex", publicUrl: "", token: ""});
/** The new token. */
const tokenForm = ref("");
/** The form of a new version. */
const versionForm = ref<ZyndexVersionRequest & { from: "instance" | "file"; newProject: boolean }>({project: "", title: "", instance: null, channel: "release", changelog: "", from: "instance", newProject: false});
/** The version whose removal is asked for. */
const removingVersion = ref<{ project: string; version: string } | null>(null);
/** The error inside the open dialog, empty without one. */
const dialogError = ref("");

/** @returns the chosen repository */
const repository = computed<ZyndexRepository | null>(() => repositories.value?.find((entry: ZyndexRepository) => entry.id === selectedRepository.value) ?? null);
/** @returns the chosen project */
const project = computed<ZyndexProject | null>(() => draft.value?.projects.find((entry: ZyndexProject) => entry.id === selectedProject.value) ?? null);
/** @returns `true` if the project form differs from the project */
const projectEdited = computed<boolean>(() => !!project.value && !!projectForm.value && JSON.stringify(formValues()) !== JSON.stringify(projectValues(project.value)));
/** @returns `true` if the index form differs from the index */
const indexEdited = computed<boolean>(() => !!draft.value && (indexForm.value.id !== draft.value.index.id || indexForm.value.title !== draft.value.index.title || indexForm.value.owner !== (draft.value.index.owner ?? "")));
/** @returns the instances to export, newest first by name */
const exportable = computed<LocalInstance[]>(() => [...instances.value].sort((a: LocalInstance, b: LocalInstance) => a.name.localeCompare(b.name)));

/**
 * @param reason a failed call
 * @returns the text to show
 */
const describe = (reason: unknown): string => {
  const status: number = reason instanceof IpcError ? reason.status : 0;
  const known: Record<number, string> = {400: "invalid", 401: "token", 403: "rights", 404: "notFound", 409: "conflict", 422: "pack", 502: "github", 503: "unavailable"};
  const key: string = known[status] ?? "failed";
  return t("pages.zyndexManager.errors." + key, {detail: reason instanceof Error ? reason.message : ""});
};

/**
 * Runs a call of the backend with the busy state and the messages.
 *
 * @param call the call
 * @param done the message after it worked, empty for none
 * @returns `true` if it worked
 */
const run = async (call: () => Promise<void>, done: string = ""): Promise<boolean> => {
  busy.value = true;
  message.value = null;
  try {
    await call();
    if (done) message.value = {text: done, error: false};
    return true;
  } catch (reason) {
    message.value = {text: describe(reason), error: true};
    return false;
  } finally {
    busy.value = false;
  }
};

/** Loads the repositories and chooses the first one. */
const loadRepositories = async (): Promise<void> => {
  await run(async () => {
    repositories.value = await zyndexRepositories();
    if (!repository.value) selectedRepository.value = repositories.value[0]?.id ?? "";
  });
  repositories.value ??= [];
};

/**
 * Loads the index of the chosen repository.
 *
 * @param reload `true` to drop the changes and load it from GitHub again
 */
const loadDraft = async (reload: boolean = false): Promise<void> => {
  draft.value = null;
  if (!repository.value?.hasToken) return;
  const id: string = repository.value.id;
  await run(async () => {
    const state: ZyndexDraftState = reload ? await discardZyndexDraft(id) : await openZyndexDraft(id);
    if (selectedRepository.value === id) take(state);
  });
};

/**
 * Takes over a state of the backend.
 *
 * @param state the draft
 */
const take = (state: ZyndexDraftState): void => {
  draft.value = state;
  indexForm.value = {id: state.index.id, title: state.index.title, owner: state.index.owner ?? ""};
  if (selectedProject.value && !state.projects.some((entry: ZyndexProject) => entry.id === selectedProject.value)) selectedProject.value = "";
  resetProjectForm();
};

/**
 * @param entry a project
 * @returns the values the form edits, in the form's shape
 */
const projectValues = (entry: ZyndexProject) => ({
  title: entry.title ?? "", slug: entry.slug ?? entry.id, summary: entry.summary ?? "", description: entry.description ?? "", owner: entry.owner ?? "",
  contributors: (entry.contributors ?? []).join(", "), tags: (entry.additionalTags ?? []).join(", "), legacyIds: (entry.legacyIds ?? []).join("\n"),
  environment: entry.environment ?? "CLIENT_ONLY", hidden: entry.hidden === true,
  style: Object.fromEntries(PICTURES.map((field) => [field, entry.style?.[field] ?? ""])) as Record<string, string>,
});

/** @returns the values of the form */
const formValues = () => projectForm.value ? {...projectForm.value, style: {...projectForm.value.style}} : null;

/** Fills the project form with the chosen project. */
const resetProjectForm = (): void => {
  projectForm.value = project.value ? projectValues(project.value) : null;
};

watch(selectedProject, resetProjectForm);
watch(selectedRepository, () => {
  selectedProject.value = "";
  void loadDraft();
});

/** Takes the edited project over into the draft. */
const saveProject = async (): Promise<void> => {
  const form = projectForm.value;
  const current = project.value;
  if (!form || !current || !repository.value) return;
  const id: string = repository.value.id;
  await run(async () => take(await saveZyndexProject(id, {
    id: current.id, title: form.title, slug: form.slug.trim(), summary: form.summary, description: form.description, owner: form.owner,
    contributors: splitList(form.contributors), additionalTags: splitList(form.tags), legacyIds: splitList(form.legacyIds),
    environment: form.environment, hidden: form.hidden, style: form.style,
  })), t("pages.zyndexManager.saved"));
};

/** Takes the edited index values over into the draft. */
const saveIndex = async (): Promise<void> => {
  if (!repository.value) return;
  const id: string = repository.value.id;
  await run(async () => take(await setZyndexIndex(id, indexForm.value)), t("pages.zyndexManager.saved"));
};

/** Opens the dialog of a new repository. */
const openRepositoryDialog = (): void => {
  dialogError.value = "";
  repositoryForm.value = {owner: "", repo: "", branch: "", folder: "zyndex", publicUrl: "", token: ""};
  dialog.value = "repository";
};

/** Adds the repository of the dialog. */
const addRepository = async (): Promise<void> => {
  busy.value = true;
  dialogError.value = "";
  try {
    const added: ZyndexRepository = await connectZyndexRepository(repositoryForm.value);
    repositoryForm.value.token = "";
    dialog.value = null;
    repositories.value = await zyndexRepositories();
    selectedRepository.value = added.id;
  } catch (reason) {
    dialogError.value = describe(reason);
  } finally {
    busy.value = false;
  }
};

/** Saves the token of the dialog. */
const saveToken = async (): Promise<void> => {
  if (!repository.value) return;
  busy.value = true;
  dialogError.value = "";
  try {
    await setZyndexToken(repository.value.id, tokenForm.value);
    tokenForm.value = "";
    dialog.value = null;
    repositories.value = await zyndexRepositories();
    await loadDraft();
  } catch (reason) {
    dialogError.value = describe(reason);
  } finally {
    busy.value = false;
  }
};

/** Forgets the chosen repository. */
const removeRepository = async (): Promise<void> => {
  const current = repository.value;
  dialog.value = null;
  if (!current) return;
  await run(async () => {
    await disconnectZyndexRepository(current.id);
    selectedRepository.value = "";
    repositories.value = await zyndexRepositories();
    selectedRepository.value = repositories.value[0]?.id ?? "";
  });
};

/**
 * Opens the dialog of a new version.
 *
 * @param newProject `true` for a new project
 */
const openVersionDialog = (newProject: boolean): void => {
  dialogError.value = "";
  versionForm.value = {project: newProject ? "" : selectedProject.value, title: "", instance: exportable.value[0]?.id ?? null, channel: "release", changelog: "",
    from: exportable.value.length > 0 ? "instance" : "file", newProject};
  dialog.value = "version";
};

/** Adds the version of the dialog. */
const addVersion = async (): Promise<void> => {
  if (!repository.value) return;
  const form = versionForm.value;
  busy.value = true;
  dialogError.value = "";
  try {
    const state: ZyndexDraftState | null = await addZyndexVersion(repository.value.id, {...form, instance: form.from === "instance" ? form.instance : null});
    if (state) {
      take(state);
      selectedProject.value = form.project.trim();
      dialog.value = null;
      message.value = {text: t("pages.zyndexManager.versionAdded", {version: state.version ?? ""}), error: false};
    }
  } catch (reason) {
    dialogError.value = describe(reason);
  } finally {
    busy.value = false;
  }
};

/** Removes the version whose removal was asked for. */
const removeVersion = async (): Promise<void> => {
  const target = removingVersion.value;
  dialog.value = null;
  if (!target || !repository.value) return;
  const id: string = repository.value.id;
  await run(async () => take(await removeZyndexVersion(id, target.project, target.version)));
};

/** Removes the chosen project. */
const removeProject = async (): Promise<void> => {
  const current = project.value;
  dialog.value = null;
  if (!current || !repository.value) return;
  const id: string = repository.value.id;
  await run(async () => take(await removeZyndexProject(id, current.id)));
};

/** Uploads the packs and writes everything with one commit. */
const publish = async (): Promise<void> => {
  if (!repository.value || !draft.value?.dirty) return;
  const id: string = repository.value.id;
  await run(async () => {
    const state: ZyndexDraftState = await publishZyndexDraft(id, commitMessage.value);
    take(state);
    commitMessage.value = "";
    message.value = {text: t("pages.zyndexManager.published", {packs: state.published?.uploaded ?? 0, files: state.published?.files ?? 0}), error: false};
  });
};

/**
 * @param entry a project
 * @returns all its versions with their channel, the newest first
 */
const versionsOf = (entry: ZyndexProject): { channel: string; version: NexProjectVersion }[] => CHANNELS
    .flatMap((channel) => (entry[channel.list] ?? []).map((version: NexProjectVersion) => ({channel: channel.id, version})))
    .sort((a, b) => (b.version.published ?? "").localeCompare(a.version.published ?? ""));

/**
 * @param entry a project
 * @param version a version
 * @returns `true` if the version still has to be uploaded
 */
const pendingUpload = (entry: ZyndexProject, version: NexProjectVersion): boolean =>
    !!draft.value?.pending.uploads.some((upload) => upload.project === entry.id && upload.version === version.id);

/**
 * @param bytes a size
 * @returns the size in MB
 */
const megabytes = (bytes: number | undefined): string => bytes === undefined || bytes < 0 ? "" : (bytes / 1024 / 1024).toFixed(1) + " MB";

/** @returns the address of the hidden project as the search finds it */
const hiddenAddress = computed<string>(() => draft.value && projectForm.value ? `${draft.value.index.id}/${projectForm.value.slug || selectedProject.value}` : "");

onMounted(() => void loadRepositories());
</script>

<template>
  <div class="zyndex-manager flex h-full w-full overflow-hidden settings">
    <aside class="zyndex-aside flex flex-col gap-2 p-3 overflow-y-auto">
      <div class="flex items-center gap-2 px-1">
        <i class="bi bi-database-gear text-xl"></i>
        <strong class="grow">{{ t('pages.zyndexManager.title') }}</strong>
      </div>
      <div class="flex gap-1">
        <select v-model="selectedRepository" class="zyn-select grow min-w-0" :disabled="!repositories || repositories.length === 0" :aria-label="t('pages.zyndexManager.repository')">
          <option v-if="repositories && repositories.length === 0" value="">{{ t('pages.zyndexManager.noRepository') }}</option>
          <option v-for="entry in repositories ?? []" :key="entry.id" :value="entry.id">{{ entry.owner }}/{{ entry.repo }}{{ entry.folder ? ' · ' + entry.folder : '' }}</option>
        </select>
        <button type="button" class="zyn-btn compact darker shrink-0" v-tooltip="t('pages.zyndexManager.addRepository')" @click="openRepositoryDialog()"><i class="bi bi-plus-lg"></i></button>
      </div>
      <template v-if="draft">
        <button type="button" class="zyndex-entry zyn-br-md" :class="{active: selectedProject === ''}" @click="selectedProject = ''"><i class="bi bi-sliders"></i><span class="truncate">{{ t('pages.zyndexManager.index') }}</span><span v-if="draft.pending.index" class="zyndex-dot"></span></button>
        <div class="flex items-center justify-between px-1 pt-2"><span class="text-xs opacity-60 uppercase">{{ t('pages.zyndexManager.projects') }}</span><button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.zyndexManager.newProject')" @click="openVersionDialog(true)"><i class="bi bi-plus-lg"></i></button></div>
        <p v-if="draft.projects.length === 0" class="text-xs opacity-50 px-1">{{ t('pages.zyndexManager.noProjects') }}</p>
        <button v-for="entry in draft.projects" :key="entry.id" type="button" class="zyndex-entry zyn-br-md" :class="{active: selectedProject === entry.id}" @click="selectedProject = entry.id">
          <img v-if="entry.style?.iconUrl" :src="entry.style.iconUrl" alt="" class="zyndex-icon zyn-br-sm" draggable="false"><i v-else class="bi bi-box-seam zyndex-icon"></i>
          <span class="truncate">{{ entry.title }}</span><i v-if="entry.hidden" class="bi bi-eye-slash opacity-50" v-tooltip="t('pages.zyndexManager.hidden')"></i><span v-if="draft.pending.changed.includes(entry.id)" class="zyndex-dot"></span>
        </button>
      </template>
    </aside>

    <main class="flex flex-col grow min-w-0 h-full">
      <div class="grow min-h-0 overflow-y-auto p-4 grid gap-4 content-start auto-rows-max">
        <Card v-if="repositories && repositories.length === 0" border-override="none" background-override="var(--zyn-ov-brighter-100)">
          <div class="flex flex-col gap-3 p-4">
            <div class="flex gap-4 items-center"><i class="bi bi-database-gear flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i><span class="font-bold">{{ t('pages.zyndexManager.welcome.title') }}</span></div>
            <p class="px-2">{{ t('pages.zyndexManager.welcome.description') }}</p>
            <div class="px-2"><button type="button" class="zyn-btn compact accent" @click="openRepositoryDialog()"><i class="bi bi-plus-lg"></i>{{ t('pages.zyndexManager.addRepository') }}</button></div>
          </div>
        </Card>

        <Card v-if="repository && !repository.hasToken" border-override="none" background-override="var(--zyn-ov-brighter-100)">
          <div class="flex flex-col gap-3 p-4">
            <p>{{ t('pages.zyndexManager.noToken') }}</p>
            <div><button type="button" class="zyn-btn compact accent" @click="tokenForm = ''; dialogError = ''; dialog = 'token'"><i class="bi bi-key"></i>{{ t('pages.zyndexManager.setToken') }}</button></div>
          </div>
        </Card>

        <p v-if="repository?.hasToken && !draft && busy" class="opacity-60 p-2">{{ t('pages.zyndexManager.loading') }}</p>

        <template v-if="draft && repository && !project">
          <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
            <div class="flex flex-col gap-2 p-4">
              <div class="flex gap-4 items-center">
                <i class="bi bi-sliders flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
                <span class="font-bold grow">{{ t('pages.zyndexManager.index') }}</span>
                <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.zyndexManager.openIndex')" @click="openExternal(draft.indexUrl)"><i class="bi bi-box-arrow-up-right"></i></button>
              </div>
              <div class="flex flex-col px-2 text-sm">
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.indexId') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.indexIdHint') }}</span></p><div class="flex items-center justify-center"><input v-model="indexForm.id" class="zyn-input zyndex-field" maxlength="64"></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.title') }}</span></p><div class="flex items-center justify-center"><input v-model="indexForm.title" class="zyn-input zyndex-field" maxlength="100"></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.owner') }}</span></p><div class="flex items-center justify-center"><input v-model="indexForm.owner" class="zyn-input zyndex-field" maxlength="100"></div></div>
              </div>
              <div class="flex justify-end px-2"><button type="button" class="zyn-btn compact darker" :disabled="busy || !indexEdited" @click="saveIndex()"><i class="bi bi-check-lg"></i>{{ t('pages.zyndexManager.apply') }}</button></div>
            </div>
          </Card>
          <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
            <div class="flex flex-col gap-2 p-4">
              <div class="flex gap-4 items-center"><i class="bi bi-github flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i><span class="font-bold grow">{{ t('pages.zyndexManager.repository') }}</span></div>
              <div class="flex flex-col px-2 text-sm">
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ repository.owner }}/{{ repository.repo }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.where', {branch: repository.branch, folder: repository.folder || '/'}) }}</span></p><div class="flex items-center justify-center"><button type="button" class="zyn-btn compact transparent" @click="openExternal('https://github.com/' + repository.owner + '/' + repository.repo)"><i class="bi bi-box-arrow-up-right"></i></button></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.token') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.tokenHint') }}</span></p><div class="flex items-center justify-center gap-2"><span class="zyndex-dots">••••••••••••</span><button type="button" class="zyn-btn compact darker" @click="tokenForm = ''; dialogError = ''; dialog = 'token'">{{ t('pages.zyndexManager.change') }}</button></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.removeRepository') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.removeRepositoryHint') }}</span></p><div class="flex items-center justify-center"><button type="button" class="zyn-btn compact darker" @click="dialog = 'removeRepository'"><i class="bi bi-trash3"></i>{{ t('pages.zyndexManager.remove') }}</button></div></div>
              </div>
            </div>
          </Card>
        </template>

        <template v-if="draft && project && projectForm">
          <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
            <div class="flex flex-col gap-2 p-4">
              <div class="flex gap-4 items-center">
                <img v-if="project.style?.iconUrl" :src="project.style.iconUrl" alt="" class="w-10 h-10 zyn-br-md object-cover" draggable="false"><i v-else class="bi bi-box-seam flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
                <span class="font-bold grow truncate">{{ project.title }}</span>
                <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.zyndexManager.removeProject')" @click="dialog = 'removeProject'"><i class="bi bi-trash3"></i></button>
              </div>
              <div class="flex flex-col px-2 text-sm">
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.title') }}</span></p><div class="flex items-center justify-center"><input v-model="projectForm.title" class="zyn-input zyndex-field" maxlength="100"></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.slug') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.slugHint', {id: project.id}) }}</span></p><div class="flex items-center justify-center"><input v-model="projectForm.slug" class="zyn-input zyndex-field" maxlength="64"></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.summary') }}</span></p><div class="flex items-center justify-center"><input v-model="projectForm.summary" class="zyn-input zyndex-field" maxlength="300"></div></div>
                <div class="flex flex-col border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.description') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.descriptionHint') }}</span></p><textarea v-model="projectForm.description" class="zyn-input zyn-textarea zyndex-description" maxlength="100000"></textarea></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.owner') }}</span></p><div class="flex items-center justify-center"><input v-model="projectForm.owner" class="zyn-input zyndex-field" maxlength="100"></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.contributors') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.listHint') }}</span></p><div class="flex items-center justify-center"><input v-model="projectForm.contributors" class="zyn-input zyndex-field"></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.tags') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.listHint') }}</span></p><div class="flex items-center justify-center"><input v-model="projectForm.tags" class="zyn-input zyndex-field"></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.environment') }}</span></p><div class="flex items-center justify-center"><select v-model="projectForm.environment" class="zyn-select"><option v-for="entry in ENVIRONMENTS" :key="entry" :value="entry">{{ t('pages.zyndexManager.environments.' + entry) }}</option></select></div></div>
                <div class="flex flex-col lg:justify-between lg:flex-row border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.hidden') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.hiddenHint', {address: hiddenAddress}) }}</span></p><div class="flex items-center justify-center"><input v-model="projectForm.hidden" type="checkbox" class="zyn-switch"></div></div>
                <div class="flex flex-col border-b py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.pictures') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.picturesHint') }}</span></p>
                  <div v-for="field in PICTURES" :key="field" class="flex items-center gap-2"><span class="zyndex-picture zyn-br-sm"><img v-if="projectForm.style[field]" :src="projectForm.style[field]" alt="" draggable="false"></span><span class="w-28 shrink-0 opacity-70">{{ t('pages.zyndexManager.picture.' + field) }}</span><input v-model="projectForm.style[field]" class="zyn-input grow min-w-0" type="url" placeholder="https://"></div>
                </div>
                <div class="flex flex-col py-2 gap-2"><p><span class="text-base">{{ t('pages.zyndexManager.fields.legacyIds') }}</span><br><span class="opacity-50">{{ t('pages.zyndexManager.fields.legacyIdsHint') }}</span></p><textarea v-model="projectForm.legacyIds" class="zyn-input zyn-textarea zyndex-legacy"></textarea></div>
              </div>
              <div class="flex justify-end gap-2 px-2"><button type="button" class="zyn-btn compact transparent" :disabled="busy || !projectEdited" @click="resetProjectForm()">{{ t('pages.zyndexManager.reset') }}</button><button type="button" class="zyn-btn compact darker" :disabled="busy || !projectEdited" @click="saveProject()"><i class="bi bi-check-lg"></i>{{ t('pages.zyndexManager.apply') }}</button></div>
            </div>
          </Card>
          <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
            <div class="flex flex-col gap-2 p-4">
              <div class="flex gap-4 items-center">
                <i class="bi bi-layers flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
                <span class="font-bold grow">{{ t('pages.zyndexManager.versions') }}</span>
                <button type="button" class="zyn-btn compact darker" @click="openVersionDialog(false)"><i class="bi bi-plus-lg"></i>{{ t('pages.zyndexManager.addVersion') }}</button>
              </div>
              <p v-if="versionsOf(project).length === 0" class="px-2 opacity-50 text-sm">{{ t('pages.zyndexManager.noVersions') }}</p>
              <div v-for="entry in versionsOf(project)" :key="entry.version.id" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3">
                <span class="flex flex-col min-w-0">
                  <span class="flex items-center gap-2"><strong>{{ entry.version.version }}</strong><span class="zyndex-channel" :class="entry.channel">{{ t('pages.library.instance.content.types.' + entry.channel) }}</span><span v-if="pendingUpload(project, entry.version)" class="zyndex-channel pending">{{ t('pages.zyndexManager.notUploaded') }}</span></span>
                  <span class="text-xs opacity-60 truncate">Minecraft {{ (entry.version.gameVersions ?? []).join(', ') }} · {{ (entry.version.modLoaders ?? []).join(', ') }}<template v-if="entry.version.published"> · {{ d(new Date(entry.version.published), {dateStyle: 'medium'}) }}</template><template v-if="entry.version.fileSize"> · {{ megabytes(entry.version.fileSize) }}</template></span>
                </span>
                <button type="button" class="zyn-btn compact transparent shrink-0" v-tooltip="t('pages.zyndexManager.removeVersion')" @click="removingVersion = {project: project.id, version: entry.version.id}; dialog = 'removeVersion'"><i class="bi bi-trash3"></i></button>
              </div>
            </div>
          </Card>
        </template>
      </div>

      <div v-if="draft" class="zyndex-footer flex flex-col gap-2 p-3">
        <p v-if="message" class="text-sm" :class="message.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ message.text }}</p>
        <div class="flex items-center gap-2">
          <span class="text-sm opacity-70 shrink-0">{{ draft.dirty ? t('pages.zyndexManager.pending', {changes: pendingCount(draft), uploads: draft.pending.uploads.length}) : t('pages.zyndexManager.upToDate') }}</span>
          <input v-model="commitMessage" class="zyn-input grow min-w-0" maxlength="500" :placeholder="t('pages.zyndexManager.commitMessage')" :disabled="!draft.dirty || busy">
          <button type="button" class="zyn-btn compact transparent shrink-0" :disabled="busy" v-tooltip="t('pages.zyndexManager.discardHint')" @click="loadDraft(true)"><i class="bi bi-arrow-counterclockwise"></i>{{ draft.dirty ? t('pages.zyndexManager.discard') : t('pages.zyndexManager.reload') }}</button>
          <button type="button" class="zyn-btn compact accent shrink-0" :disabled="busy || !draft.dirty" @click="publish()"><i class="bi" :class="busy ? 'bi-arrow-repeat zyndex-spin' : 'bi-cloud-arrow-up'"></i>{{ t('pages.zyndexManager.publish') }}</button>
        </div>
      </div>
      <p v-else-if="message" class="p-3 text-sm" :class="message.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ message.text }}</p>
    </main>

    <ModalDialog v-if="dialog === 'repository'" icon="bi bi-github" :title="t('pages.zyndexManager.addRepository')" width="min(34rem, 92vw)" :draggable="false" :closable="!busy" fixed @close="dialog = null">
      <div class="flex flex-col gap-3 py-2">
        <div class="flex gap-2"><label class="flex flex-col gap-1 grow"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.fields.repoOwner') }}</span><input v-model="repositoryForm.owner" class="zyn-input" maxlength="100" placeholder="zyneonapex"></label><label class="flex flex-col gap-1 grow"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.fields.repoName') }}</span><input v-model="repositoryForm.repo" class="zyn-input" maxlength="100" placeholder="nex-repository"></label></div>
        <div class="flex gap-2"><label class="flex flex-col gap-1 grow"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.fields.branch') }}</span><input v-model="repositoryForm.branch" class="zyn-input" maxlength="200" :placeholder="t('pages.zyndexManager.fields.branchPlaceholder')"></label><label class="flex flex-col gap-1 grow"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.fields.folder') }}</span><input v-model="repositoryForm.folder" class="zyn-input" maxlength="200"></label></div>
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.fields.publicUrl') }}</span><input v-model="repositoryForm.publicUrl" class="zyn-input" type="url" maxlength="300" :placeholder="t('pages.zyndexManager.fields.publicUrlPlaceholder')"></label>
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.token') }}</span><input v-model="repositoryForm.token" class="zyn-input" type="password" autocomplete="off" maxlength="512" spellcheck="false"></label>
        <p class="text-xs opacity-60">{{ t('pages.zyndexManager.tokenHelp') }}</p>
        <p v-if="dialogError" class="text-xs zyn-text-danger-alt">{{ dialogError }}</p>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" :disabled="busy" @click="dialog = null">{{ t('pages.zyndexManager.cancel') }}</button>
          <button type="button" class="zyn-btn compact accent" :disabled="busy || !repositoryForm.owner.trim() || !repositoryForm.repo.trim() || !repositoryForm.token.trim()" @click="addRepository()"><i class="bi" :class="busy ? 'bi-arrow-repeat zyndex-spin' : 'bi-plus-lg'"></i>{{ t('pages.zyndexManager.add') }}</button>
        </div>
      </template>
    </ModalDialog>

    <ModalDialog v-if="dialog === 'token'" icon="bi bi-key" :title="t('pages.zyndexManager.setToken')" width="min(30rem, 92vw)" :draggable="false" :closable="!busy" fixed @close="dialog = null">
      <div class="flex flex-col gap-3 py-2">
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.token') }}</span><input v-model="tokenForm" class="zyn-input" type="password" autocomplete="off" maxlength="512" spellcheck="false"></label>
        <p class="text-xs opacity-60">{{ t('pages.zyndexManager.tokenHelp') }}</p>
        <p v-if="dialogError" class="text-xs zyn-text-danger-alt">{{ dialogError }}</p>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" :disabled="busy" @click="dialog = null">{{ t('pages.zyndexManager.cancel') }}</button>
          <button type="button" class="zyn-btn compact accent" :disabled="busy || !tokenForm.trim()" @click="saveToken()"><i class="bi" :class="busy ? 'bi-arrow-repeat zyndex-spin' : 'bi-check-lg'"></i>{{ t('pages.zyndexManager.save') }}</button>
        </div>
      </template>
    </ModalDialog>

    <ModalDialog v-if="dialog === 'version'" icon="bi bi-box-seam" :title="t(versionForm.newProject ? 'pages.zyndexManager.newProject' : 'pages.zyndexManager.addVersion')" width="min(34rem, 92vw)" :draggable="false" :closable="!busy" fixed @close="dialog = null">
      <div class="flex flex-col gap-3 py-2">
        <template v-if="versionForm.newProject">
          <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.fields.projectId') }}</span><input v-model="versionForm.project" class="zyn-input" maxlength="64" placeholder="essentialplus-vr"><span class="text-xs opacity-50">{{ t('pages.zyndexManager.fields.projectIdHint') }}</span></label>
          <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.fields.title') }}</span><input v-model="versionForm.title" class="zyn-input" maxlength="100" :placeholder="t('pages.zyndexManager.fields.titlePlaceholder')"></label>
        </template>
        <div class="zyn-segmented self-start"><button type="button" :class="{active: versionForm.from === 'instance'}" :disabled="exportable.length === 0" @click="versionForm.from = 'instance'"><i class="bi bi-collection mr-1"></i>{{ t('pages.zyndexManager.fromInstance') }}</button><button type="button" :class="{active: versionForm.from === 'file'}" @click="versionForm.from = 'file'"><i class="bi bi-file-earmark-zip mr-1"></i>{{ t('pages.zyndexManager.fromFile') }}</button></div>
        <label v-if="versionForm.from === 'instance'" class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.instance') }}</span><select v-model="versionForm.instance" class="zyn-select"><option v-for="entry in exportable" :key="entry.id" :value="entry.id">{{ entry.name }} · {{ entry.version }} · Minecraft {{ entry.minecraftVersion }}</option></select><span class="text-xs opacity-50">{{ t('pages.zyndexManager.instanceHint') }}</span></label>
        <p v-else class="text-xs opacity-60">{{ t('pages.zyndexManager.fileHint') }}</p>
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.channel') }}</span><select v-model="versionForm.channel" class="zyn-select"><option v-for="channel in CHANNELS" :key="channel.id" :value="channel.id">{{ t('pages.library.instance.content.types.' + channel.id) }}</option></select></label>
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('pages.zyndexManager.changelog') }}</span><textarea v-model="versionForm.changelog" class="zyn-input zyn-textarea zyndex-changelog" maxlength="20000"></textarea></label>
        <p v-if="dialogError" class="text-xs zyn-text-danger-alt">{{ dialogError }}</p>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" :disabled="busy" @click="dialog = null">{{ t('pages.zyndexManager.cancel') }}</button>
          <button type="button" class="zyn-btn compact accent" :disabled="busy || !versionForm.project.trim() || (versionForm.from === 'instance' && !versionForm.instance)" @click="addVersion()"><i class="bi" :class="busy ? 'bi-arrow-repeat zyndex-spin' : 'bi-plus-lg'"></i>{{ t(versionForm.from === 'file' ? 'pages.zyndexManager.chooseFile' : 'pages.zyndexManager.add') }}</button>
        </div>
      </template>
    </ModalDialog>

    <ModalDialog v-if="dialog === 'removeRepository' || dialog === 'removeProject' || dialog === 'removeVersion'" icon="bi bi-trash3" :title="t('pages.zyndexManager.confirm.' + dialog + '.title')" width="min(28rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="dialog = null">
      <p class="py-2">{{ t('pages.zyndexManager.confirm.' + dialog + '.message', {name: dialog === 'removeProject' ? project?.title ?? '' : dialog === 'removeVersion' ? removingVersion?.version ?? '' : (repository ? repository.owner + '/' + repository.repo : '')}) }}</p>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" @click="dialog = null">{{ t('pages.zyndexManager.cancel') }}</button>
          <button type="button" class="zyn-btn compact accent" @click="dialog === 'removeProject' ? removeProject() : dialog === 'removeVersion' ? removeVersion() : removeRepository()"><i class="bi bi-trash3"></i>{{ t('pages.zyndexManager.remove') }}</button>
        </div>
      </template>
    </ModalDialog>
  </div>
</template>

<style scoped>
.zyndex-aside {
  width: 16rem;
  flex-shrink: 0;
  background: var(--zyn-ov-darker-200);
  border-right: 1px solid var(--zyn-ov-brighter-100);
}

.zyndex-entry {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  width: 100%;
  padding: 0.35rem 0.5rem;
  text-align: left;
  font-size: 0.875rem;
}

.zyndex-entry:hover {
  background: var(--zyn-ov-brighter-100);
}

.zyndex-entry.active {
  background: var(--zyn-ov-brighter-200);
}

.zyndex-icon {
  width: 1.5rem;
  height: 1.5rem;
  flex-shrink: 0;
  object-fit: cover;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.zyndex-dot {
  width: 0.45rem;
  height: 0.45rem;
  margin-left: auto;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--zyn-warning);
}

.zyndex-field {
  width: min(22rem, 100%);
}

.zyndex-description {
  min-height: 10rem;
  resize: vertical;
}

.zyndex-legacy,
.zyndex-changelog {
  min-height: 5rem;
  resize: vertical;
}

.zyndex-picture {
  width: 2rem;
  height: 2rem;
  flex-shrink: 0;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
}

.zyndex-picture img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.zyndex-dots {
  letter-spacing: 0.1em;
  opacity: 0.6;
}

.zyndex-channel {
  padding: 0 0.45rem;
  border-radius: 999px;
  font-size: 0.65rem;
  font-weight: 600;
  line-height: 1.15rem;
  background: var(--zyn-ov-brighter-200);
}

.zyndex-channel.release {
  background: color-mix(in srgb, #22c55e 35%, transparent);
}

.zyndex-channel.beta {
  background: color-mix(in srgb, #3b82f6 35%, transparent);
}

.zyndex-channel.alpha {
  background: color-mix(in srgb, #ef4444 35%, transparent);
}

.zyndex-channel.pending {
  background: color-mix(in srgb, var(--zyn-warning) 35%, transparent);
}

.zyndex-footer {
  border-top: 1px solid var(--zyn-ov-brighter-100);
  background: var(--zyn-ov-darker-100);
}

.zyndex-spin {
  display: inline-block;
  animation: zyndex-spin 1s linear infinite;
}

@keyframes zyndex-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
