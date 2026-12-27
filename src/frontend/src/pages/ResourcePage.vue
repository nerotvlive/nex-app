<script setup lang="ts">
import {computed, inject, onActivated, ref, shallowRef, watch} from "vue";
import {useRoute, useRouter} from "vue-router";
import {useI18n} from "vue-i18n";
import Card from "../components/shared/desktopelements/Card.vue";
import MarkdownView from "../components/shared/desktopelements/MarkdownView.vue";
import ImageViewer from "../components/shared/desktopelements/ImageViewer.vue";
import GalleryGrid from "../components/shared/gallery/GalleryGrid.vue";
import GalleryTile from "../components/shared/gallery/GalleryTile.vue";
import LibraryTabs, {type LibraryTab} from "../components/shared/library/LibraryTabs.vue";
import InstallButton from "../components/shared/install/InstallButton.vue";
import {openExternal} from "../assets/zyneon/scripts/shared";
import {contentKindOf, copyPicture, installedProjects, type ContentFileKind} from "../assets/zyneon/scripts/content";
import {activeTabId, showOrOpenTab, TAB_PAGE, useTabTitle} from "../assets/zyneon/scripts/tabs";
import {usePageQuery} from "../assets/zyneon/scripts/pageQuery";
import {cachedResource, cachedVersions, loadDependencyProjects, loadResource, loadVersions, resourcePath, type DependencyProject, type ResourceDependency, type ResourceDependencyType, prefetchResource, resourcePreview, SEARCH_SOURCES, type ResourceDetails, type ResourceLink, type ResourcePicture, shortAuthors, type ResourcePreview, type ResourceVersion, type ResourceVersionPage, type SearchSource, type SourceId, PROJECT_KINDS, type ProjectKind, isZyndexSource} from "../assets/zyneon/scripts/search";

import {useDiscordState} from "../assets/zyneon/scripts/discord";

const {t, n, te} = useI18n();
const route = useRoute();
const router = useRouter();

/** The tab this page is kept for, `null` without tabs; see `pageKey` in `tabs.ts` (`tab-<id>:<path>`). */
const ownTab: number | null = ((): number | null => {
  const match: RegExpExecArray | null = /^tab-(\d+):/.exec(inject(TAB_PAGE, null) ?? "");
  return match ? Number(match[1]) : null;
})();

/** The source of the shown project, `null` if the address named none that exists. */
const source = shallowRef<SearchSource | null>(null);
/** The id of the shown project, empty if the address named none. */
const projectId = ref<string>("");
/** The loaded project, `null` while it loads or if it failed. */
const details = ref<ResourceDetails | null>(null);
/** What the search knew about the project, shown until the details are there. */
const preview = ref<ResourcePreview | null>(null);
/** `true` while the project loads. */
const loading = ref(false);
/** `true` if the last load failed. */
const failed = ref(false);
/** Counts the loads, so an answer that arrives late doesn't replace a newer one. */
let generation = 0;

/** A source that has the shown project. */
interface AvailableSource {
  /** The source. */
  source: SearchSource;
  /** The id of the project at the source. */
  id: string;
}

/** The sources that have the project, as the address names them. */
const available = shallowRef<AvailableSource[]>([]);

/** The kind of the project as the address names it, `null` if it names none. */
const kind = ref<ProjectKind | null>(null);
/** The instance to install into as the address names it, `null` to ask on every install. */
const targetInstance = ref<string | null>(null);
/** The projects in the target instance, as `source:projectId` keys. */
const installedKeys = ref<Set<string>>(new Set());

/** @returns `true` if the project is in the target instance at any of its sources */
const installed = computed<boolean>(() => available.value.some((entry: AvailableSource) => installedKeys.value.has(`${entry.source.id}:${entry.id}`)));

/** Loads which projects are in the target instance. */
const loadInstalled = async (): Promise<void> => {
  const folder: ContentFileKind | null = kind.value ? contentKindOf(kind.value) : null;
  const instance: string | null = targetInstance.value;
  if (!instance || !folder) {
    installedKeys.value = new Set();
    return;
  }
  try {
    const keys: Set<string> = await installedProjects(instance, folder);
    if (instance === targetInstance.value) {
      installedKeys.value = keys;
    }
  } catch {
    installedKeys.value = new Set();
  }
};

watch([kind, targetInstance], () => void loadInstalled());

/**
 * @param value a value of the address
 * @returns the value if it is a single text that isn't empty, `null` otherwise
 */
const queryText = (value: unknown): string | null => typeof value === "string" && value !== "" ? value : null;

/** @returns what the head of the page shows: the details, else the preview */
const head = computed<ResourcePreview | null>(() => details.value ?? preview.value);

useDiscordState(() => head.value?.title);

/** Loads the shown project, cached details are shown at once. */
const load = async (): Promise<void> => {
  const current: number = ++generation;
  failed.value = false;
  if (!source.value || !projectId.value) {
    details.value = null;
    preview.value = null;
    return;
  }
  const sourceId: SourceId = source.value.id as SourceId;
  details.value = cachedResource(sourceId, projectId.value);
  preview.value = resourcePreview(sourceId, projectId.value);
  if (details.value) {
    loading.value = false;
    prefetchOthers();
    return;
  }
  loading.value = true;
  try {
    const result: ResourceDetails = await loadResource(sourceId, projectId.value);
    if (current === generation) {
      details.value = result;
      prefetchOthers();
    }
  } catch {
    if (current === generation) {
      failed.value = true;
    }
  } finally {
    if (current === generation) {
      loading.value = false;
    }
  }
};

/** Loads the project at the other sources in the background, so switching shows it at once. */
const prefetchOthers = (): void => {
  for (const entry of available.value) {
    if (entry.source.id !== source.value?.id) {
      prefetchResource(entry.source.id as SourceId, entry.id);
    }
  }
};

/**
 * Takes the project from the address. The page is kept while other tabs are shown, so the address only counts while
 * the own tab is the shown one (another project page in another tab must not change this one), and the same project is
 * not loaded again. The address names the project per source
 * (`?source=modrinth&modrinth=<id>&curseforge=<id>`), `id` is the project at `source` for older links.
 */
const follow = (): void => {
  if (route.path !== "/resource" || (ownTab !== null && activeTabId.value !== ownTab)) {
    return;
  }
  const entries: AvailableSource[] = [];
  for (const candidate of SEARCH_SOURCES) {
    const id: unknown = route.query[candidate.id] ?? (route.query.source === candidate.id ? route.query.id : undefined);
    if (typeof id === "string" && id !== "") {
      entries.push({source: candidate, id});
    }
  }
  available.value = entries;
  const named: string | null = queryText(route.query.kind);
  kind.value = PROJECT_KINDS.find((entry: ProjectKind) => entry === named) ?? null;
  targetInstance.value = queryText(route.query.instance);
  const shown: AvailableSource | null = entries.find((entry: AvailableSource) => entry.source.id === route.query.source) ?? entries[0] ?? null;
  const nextSource: SearchSource | null = shown?.source ?? null;
  const nextId: string = shown?.id ?? "";
  if (nextSource?.id === source.value?.id && nextId === projectId.value && (details.value || loading.value)) {
    return;
  }
  source.value = nextSource;
  projectId.value = nextId;
  resetVersions();
  void load();
};

/**
 * Shows the project at another source.
 *
 * @param entry the source to show
 */
const switchSource = (entry: AvailableSource): void => {
  if (entry.source.id !== source.value?.id) {
    void router.replace({path: "/resource", query: {...route.query, source: entry.source.id}});
  }
};

/** The tab of the page that is shown. */
const tab = ref<string>("description");

/** @returns the tabs of the page */
const tabs = computed<LibraryTab[]>(() => [
  {id: "description", icon: "icon-file-text", label: t("pages.resource.tabs.description")},
  {id: "versions", icon: "icon-layers", label: t("pages.resource.tabs.versions")},
  ...(hasDependencies.value ? [{id: "dependencies", icon: "icon-network", label: t("pages.resource.tabs.dependencies")}] : []),
  ...((details.value?.gallery.length ?? 0) > 0 ? [{id: "gallery", icon: "icon-image", label: t("pages.resource.tabs.gallery")}] : []),
]);

/** @returns `true` if the source tells the dependencies of a version; modpacks bring their content with them */
const hasDependencies = computed<boolean>(() => (source.value?.id === "modrinth" || source.value?.id === "curseforge") && kind.value !== "modpack");

/** The open tab lives in the address (`tab`), so back and forward in the tab of the app step through the tabs. */
const pageQuery = usePageQuery({
  path: "/resource",
  read: () => ({tab: tab.value}),
  apply: (state) => {
    if (state.tab) tab.value = state.tab;
  }
});

watch(hasDependencies, (shown: boolean) => {
  if (!shown && tab.value === "dependencies") pageQuery.quietly(() => tab.value = "description");
});

/** Leaves the gallery once the project is loaded and has no pictures, not while it is still loading. */
watch(() => details.value ? details.value.gallery.length : -1, (count: number) => {
  if (count === 0 && tab.value === "gallery") pageQuery.quietly(() => tab.value = "description");
});

/** How many versions are shown at first and added per click. */
const VERSION_STEP = 50;

/** The versions loaded so far, `null` before they are loaded. */
const versions = ref<ResourceVersionPage | null>(null);
/** `true` while versions load. */
const versionsLoading = ref(false);
/** `true` if loading versions failed. */
const versionsFailed = ref(false);
/** The Minecraft version the list is filtered by, empty for all. */
const gameVersionFilter = ref("");
/** The loader the list is filtered by, empty for all. */
const loaderFilter = ref("");
/** How many of the matching versions are shown. */
const shownVersions = ref(VERSION_STEP);
/** Counts the loads of versions, so a late answer of another project is dropped. */
let versionGeneration = 0;

/** Forgets the versions of the project shown before. */
const resetVersions = (): void => {
  versionGeneration++;
  versions.value = null;
  versionsLoading.value = false;
  versionsFailed.value = false;
  gameVersionFilter.value = "";
  loaderFilter.value = "";
  shownVersions.value = VERSION_STEP;
};

/**
 * Loads the versions of the shown project.
 *
 * @param more `true` to load the next page of a source that sends pages
 */
const fetchVersions = async (more: boolean = false): Promise<void> => {
  if (!source.value || !projectId.value || versionsLoading.value) {
    return;
  }
  const current: number = ++versionGeneration;
  const sourceId: SourceId = source.value.id as SourceId;
  if (!more) {
    versions.value = cachedVersions(sourceId, projectId.value);
    if (versions.value) {
      return;
    }
  }
  versionsLoading.value = true;
  versionsFailed.value = false;
  try {
    const page: ResourceVersionPage = await loadVersions(sourceId, projectId.value, more);
    if (current === versionGeneration) {
      versions.value = page;
    }
  } catch {
    if (current === versionGeneration) {
      versionsFailed.value = true;
    }
  } finally {
    if (current === versionGeneration) {
      versionsLoading.value = false;
    }
  }
};

watch(() => [tab.value, source.value, projectId.value], () => {
  if ((tab.value === "versions" || tab.value === "dependencies") && !versions.value) {
    void fetchVersions();
  }
});


/** @returns the Minecraft versions of the loaded versions, the newest first */
const versionGameVersions = computed<string[]>(() => {
  const all: Set<string> = new Set((versions.value?.versions ?? []).flatMap((version: ResourceVersion) => version.gameVersions));
  return [...all];
});

/** @returns the loaders of the loaded versions */
const versionLoaders = computed<string[]>(() => [...new Set((versions.value?.versions ?? []).flatMap((version: ResourceVersion) => version.loaders))].sort());

/** @returns the loaded versions that match the filters */
const matchingVersions = computed<ResourceVersion[]>(() => (versions.value?.versions ?? []).filter((version: ResourceVersion) =>
    (!gameVersionFilter.value || version.gameVersions.includes(gameVersionFilter.value)) && (!loaderFilter.value || version.loaders.includes(loaderFilter.value))));

/** The order the groups of dependencies are shown in. */
const DEPENDENCY_ORDER: ResourceDependencyType[] = ["required", "optional", "embedded", "incompatible"];

/** @returns the version whose dependencies are shown: the newest one that matches the filters */
const dependencyVersion = computed<ResourceVersion | null>(() => matchingVersions.value[0] ?? null);

/** The names and icons of the projects of the shown dependencies, by id. */
const dependencyProjects = shallowRef<Map<string, DependencyProject>>(new Map());
/** `true` while the projects of the dependencies load. */
const dependenciesLoading = ref(false);
/** `true` if loading the projects of the dependencies failed. */
const dependenciesFailed = ref(false);
/** Counts the loads of dependency projects, so a late answer of another version is dropped. */
let dependencyGeneration = 0;

/** Loads the names and icons of the dependencies of the shown version. */
const fetchDependencyProjects = async (): Promise<void> => {
  const version: ResourceVersion | null = dependencyVersion.value;
  const current: number = ++dependencyGeneration;
  if (!source.value || !version || version.dependencies.length === 0) {
    dependencyProjects.value = new Map();
    dependenciesLoading.value = false;
    return;
  }
  dependenciesLoading.value = true;
  dependenciesFailed.value = false;
  try {
    const projects: Map<string, DependencyProject> = await loadDependencyProjects(source.value.id as SourceId, version.dependencies.map((dependency: ResourceDependency) => dependency.project));
    if (current === dependencyGeneration) dependencyProjects.value = projects;
  } catch {
    if (current === dependencyGeneration) dependenciesFailed.value = true;
  } finally {
    if (current === dependencyGeneration) dependenciesLoading.value = false;
  }
};

watch(() => [tab.value, dependencyVersion.value?.id], () => {
  if (tab.value === "dependencies") void fetchDependencyProjects();
});

/** @returns the dependencies of the shown version in groups, empty groups left out */
const dependencyGroups = computed<{ type: ResourceDependencyType; dependencies: ResourceDependency[] }[]>(() => DEPENDENCY_ORDER
    .map((type: ResourceDependencyType) => ({type, dependencies: (dependencyVersion.value?.dependencies ?? []).filter((dependency: ResourceDependency) => dependency.type === type)}))
    .filter((group) => group.dependencies.length > 0));

/**
 * Opens the page of a dependency.
 *
 * @param dependency the dependency
 */
const openDependency = (dependency: ResourceDependency): void => {
  if (!source.value) return;
  const project: DependencyProject | undefined = dependencyProjects.value.get(dependency.project);
  void router.push(showOrOpenTab(resourcePath([{id: source.value.id as SourceId, projectId: dependency.project, url: ""}], {kind: project?.kind ?? undefined, instance: targetInstance.value})).path);
};

watch([gameVersionFilter, loaderFilter], () => {
  shownVersions.value = VERSION_STEP;
});

/** @returns `true` if the source has versions that are not loaded yet */
const moreAtSource = computed<boolean>(() => !!versions.value && versions.value.versions.length < versions.value.total);

/** Shows more of the matching versions, and loads the next page from the source once the loaded ones are all shown. */
const showMoreVersions = (): void => {
  if (shownVersions.value < matchingVersions.value.length) {
    shownVersions.value += VERSION_STEP;
  } else if (moreAtSource.value) {
    shownVersions.value += VERSION_STEP;
    void fetchVersions(true);
  }
};

/**
 * @param versionsOfFile the Minecraft versions of a version, the newest first
 * @returns a short text: the newest ones and how many more there are
 */
const gameVersionSummary = (versionsOfFile: string[]): string => versionsOfFile.length > 3 ? `${versionsOfFile.slice(0, 3).join(", ")} +${versionsOfFile.length - 3}` : versionsOfFile.join(", ");

watch(() => route.fullPath, follow, {immediate: true});

onActivated(follow);

useTabTitle(() => head.value?.title ?? null, () => "icon-package");

/** The index of the gallery picture shown in the viewer, `null` while the viewer is closed. */
const shownPicture = ref<number | null>(null);

/** @returns the pictures of the gallery for the viewer */
const viewerItems = computed(() => (details.value?.gallery ?? []).map((entry) => ({src: entry.full, title: entry.title, name: entry.title || head.value?.title || "picture", source: /^https?:\/\//.test(entry.full) ? {url: entry.full} : undefined})));

/** A short note after copying a gallery picture, `null` without one. */
const galleryNote = ref<{ text: string, error: boolean } | null>(null);

/**
 * Copies a picture of the gallery in full size to the clipboard.
 *
 * @param picture the picture
 */
const copyGalleryPicture = async (picture: ResourcePicture): Promise<void> => {
  const copied: boolean = await copyPicture(picture.full);
  galleryNote.value = {text: t(copied ? "pages.library.instance.content.copied" : "pages.library.instance.content.copyError"), error: !copied};
};

watch(details, () => {
  shownPicture.value = null;
});

/**
 * @param iso a date as ISO text
 * @returns the date in the language of the app, empty if there is none
 */
const formatDate = (iso: string): string => iso ? new Date(iso).toLocaleDateString(undefined, {year: "numeric", month: "short", day: "numeric"}) : "";

/**
 * @param link a link of the project
 * @returns its name in the language of the app
 */
const linkLabel = (link: ResourceLink): string => te(`pages.resource.links.${link.kind}`) ? t(`pages.resource.links.${link.kind}`) : link.kind;
</script>

<template>
  <div class="resource-page w-full h-full overflow-hidden overflow-y-auto" data-gamepad-zone="resource" data-gamepad-tabs="page">
    <div class="resource-inner flex flex-col gap-4 p-4">
      <Card v-if="!source || !projectId">
        <p class="p-4 opacity-70">{{ t("pages.resource.missing") }}</p>
      </Card>
      <Card v-else-if="failed && !head">
        <div class="flex flex-col items-start gap-2 p-4">
          <p class="zyn-text-danger-alt">{{ t("pages.resource.failed", {source: source.name}) }}</p>
          <button type="button" class="zyn-btn compact darker" @click="load()"><i class="icon-rotate-cw"></i>{{ t("pages.resource.retry") }}</button>
        </div>
      </Card>
      <Card v-else-if="!head">
        <p class="p-4 opacity-70">{{ t("pages.resource.loading") }}</p>
      </Card>
      <template v-else-if="head && source">
        <Card>
          <div class="resource-head flex gap-4 p-4">
            <div class="resource-icon zyn-br-md">
              <img v-if="head.iconUrl" :src="head.iconUrl" alt="" draggable="false">
              <i v-else class="icon-package"></i>
            </div>
            <div class="flex flex-col gap-1 min-w-0 grow">
              <div class="flex flex-wrap items-baseline gap-2">
                <h1 class="resource-title">{{ head.title }}</h1>
                <span v-if="head.authors.length > 0" class="opacity-70" v-tooltip="shortAuthors(head.authors).more > 0 ? head.authors.join(', ') : ''">{{ t("pages.search.results.by", {author: shortAuthors(head.authors).shown}) }}<template v-if="shortAuthors(head.authors).more > 0">{{ t("pages.resource.moreAuthors", {count: shortAuthors(head.authors).more}) }}</template></span>
              </div>
              <p class="opacity-85">{{ head.summary }}</p>
              <div class="resource-stats flex flex-wrap items-center gap-3 mt-auto">
                <button v-for="entry in available" :key="entry.source.id" type="button" class="resource-badge" :class="{active: entry.source.id === source.id}" :style="{'--badge-color': entry.source.color, '--badge-text': entry.source.textColor}" v-tooltip="entry.source.id === source.id || available.length < 2 ? null : t('pages.resource.switchSource', {source: entry.source.name})" @click="switchSource(entry)">{{ entry.source.name }}</button>
                <span v-if="!isZyndexSource(source.id)" v-tooltip="n(head.downloads)"><i class="icon-download"></i> {{ n(head.downloads) }}</span>
                <span v-if="details && details.followers !== null"><i class="icon-heart"></i> {{ n(details.followers) }}</span>
                <span v-if="head.updated"><i class="icon-refresh-cw"></i> {{ formatDate(head.updated) }}</span>
              </div>
            </div>
            <div class="resource-actions flex flex-col gap-1">
              <button v-if="!isZyndexSource(source.id)" type="button" class="zyn-btn compact darker" :disabled="!head.url" @click="openExternal(head.url)"><i class="icon-square-arrow-out-up-right"></i>{{ t("pages.search.results.showAt", {source: source.name}) }}</button>
              <InstallButton v-if="kind" class="zyn-btn compact resource-install" :style="{'--install-bg': source.color, '--install-fg': source.textColor}" :kind="kind" :source="source.id as SourceId" :project-id="projectId" :title="head.title" :icon-url="head.iconUrl" :instance="targetInstance" :installed="installed" @installed="loadInstalled()"/>
              <button v-else type="button" class="zyn-btn compact resource-install" :style="{'--install-bg': source.color, '--install-fg': source.textColor}" v-tooltip="t('pages.search.results.installSoon')" disabled><i class="icon-download"></i>{{ t("pages.search.results.install") }}</button>
            </div>
          </div>
        </Card>
        <Card v-if="!details">
          <div class="flex flex-col items-start gap-2 p-4">
            <template v-if="failed">
              <p class="zyn-text-danger-alt">{{ t("pages.resource.failed", {source: source.name}) }}</p>
              <button type="button" class="zyn-btn compact darker" @click="load()"><i class="icon-rotate-cw"></i>{{ t("pages.resource.retry") }}</button>
            </template>
            <p v-else class="opacity-70"><i class="icon-refresh-cw resource-spin"></i> {{ t("pages.resource.loading") }}</p>
          </div>
        </Card>
        <div v-else class="resource-columns flex gap-4">
          <Card class="resource-body">
            <LibraryTabs v-model="tab" :tabs="tabs" disableTopBorder/>
            <div v-if="tab === 'description'" class="p-4">
              <MarkdownView v-if="details.body.trim() !== ''" :source="details.body"/>
              <p v-else class="opacity-70">{{ t("pages.resource.noDescription") }}</p>
            </div>
            <div v-else-if="tab === 'gallery'" class="flex flex-col gap-2 p-3">
              <p v-if="galleryNote" class="text-xs" :class="galleryNote.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ galleryNote.text }}</p>
              <GalleryGrid>
                <GalleryTile v-for="(entry, index) in details.gallery" :key="entry.url" :src="entry.url" :alt="entry.title || head.title" :caption="entry.title" @open="shownPicture = index">
                  <button type="button" class="zyn-btn compact transparent" v-tooltip="t('pages.library.instance.content.copyPicture')" @click="copyGalleryPicture(entry)"><i class="icon-clipboard"></i></button>
                </GalleryTile>
              </GalleryGrid>
            </div>
            <div v-else-if="tab === 'dependencies'" class="flex flex-col gap-2 p-3">
              <div v-if="versions && versions.versions.length > 0" class="flex flex-wrap gap-2">
                <select v-model="gameVersionFilter" class="zyn-select resource-select"><option value="">{{ t("pages.resource.versions.allGameVersions") }}</option><option v-for="version in versionGameVersions" :key="version" :value="version">{{ version }}</option></select>
                <select v-if="versionLoaders.length > 0" v-model="loaderFilter" class="zyn-select resource-select"><option value="">{{ t("pages.resource.versions.allLoaders") }}</option><option v-for="loader in versionLoaders" :key="loader" :value="loader">{{ loader }}</option></select>
              </div>
              <p v-if="dependencyVersion" class="opacity-50 text-sm px-1">{{ t("pages.resource.dependencies.of", {version: dependencyVersion.name}) }}</p>
              <p v-if="versionsLoading || dependenciesLoading" class="opacity-70 p-1"><i class="icon-refresh-cw resource-spin"></i> {{ t("pages.resource.dependencies.loading") }}</p>
              <div v-else-if="versionsFailed || dependenciesFailed" class="flex flex-col items-start gap-2 p-1">
                <p class="zyn-text-danger-alt">{{ t("pages.resource.dependencies.failed", {source: source.name}) }}</p>
                <button type="button" class="zyn-btn compact darker" @click="versionsFailed ? fetchVersions() : fetchDependencyProjects()"><i class="icon-rotate-cw"></i>{{ t("pages.resource.retry") }}</button>
              </div>
              <p v-else-if="versions && !dependencyVersion" class="opacity-70 p-1">{{ t("pages.resource.versions.empty") }}</p>
              <p v-else-if="dependencyVersion && dependencyGroups.length === 0" class="opacity-70 p-1">{{ t("pages.resource.dependencies.none") }}</p>
              <template v-else>
                <div v-for="group in dependencyGroups" :key="group.type" class="flex flex-col gap-1">
                  <strong class="px-1 pt-1">{{ t(`pages.resource.dependencies.${group.type}`) }}</strong>
                  <template v-for="dependency in group.dependencies" :key="dependency.project">
                    <button v-if="dependencyProjects.get(dependency.project)" type="button" class="resource-dependency zyn-ov-darker-200 zyn-br-md" @click="openDependency(dependency)">
                      <img v-if="dependencyProjects.get(dependency.project)?.iconUrl" :src="dependencyProjects.get(dependency.project)?.iconUrl ?? ''" alt="" class="resource-dependency-icon zyn-br-sm" loading="lazy" draggable="false">
                      <span v-else class="resource-dependency-icon zyn-br-sm resource-dependency-placeholder"><i class="icon-box"></i></span>
                      <span class="flex flex-col min-w-0 text-left"><span class="font-bold truncate">{{ dependencyProjects.get(dependency.project)?.title }}</span><span class="text-xs opacity-50 truncate">{{ dependencyProjects.get(dependency.project)?.summary }}</span></span>
                      <i class="icon-chevron-right opacity-50 ml-auto"></i>
                    </button>
                    <div v-else class="resource-dependency zyn-ov-darker-200 zyn-br-md opacity-50"><span class="resource-dependency-icon zyn-br-sm resource-dependency-placeholder"><i class="icon-circle-question-mark"></i></span><span class="truncate">{{ t("pages.resource.dependencies.unknown", {id: dependency.project}) }}</span></div>
                  </template>
                </div>
              </template>
            </div>
            <div v-else class="flex flex-col gap-2 p-3">
              <div v-if="versions && versions.versions.length > 0" class="flex flex-wrap gap-2">
                <select v-model="gameVersionFilter" class="zyn-select resource-select"><option value="">{{ t("pages.resource.versions.allGameVersions") }}</option><option v-for="version in versionGameVersions" :key="version" :value="version">{{ version }}</option></select>
                <select v-if="versionLoaders.length > 0" v-model="loaderFilter" class="zyn-select resource-select"><option value="">{{ t("pages.resource.versions.allLoaders") }}</option><option v-for="loader in versionLoaders" :key="loader" :value="loader">{{ loader }}</option></select>
              </div>
              <div v-for="version in matchingVersions.slice(0, shownVersions)" :key="version.id" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3 resource-version">
                <div class="flex flex-col min-w-0">
                  <div class="flex items-center gap-2 min-w-0"><span class="resource-version-type" :class="version.type" v-tooltip="t(`pages.resource.versions.${version.type}`)">{{ t(`pages.resource.versions.${version.type}`).charAt(0) }}</span><strong class="resource-version-name">{{ version.name }}</strong><span v-if="version.number" class="resource-version-number">{{ version.number }}</span></div>
                  <div class="resource-version-meta"><span v-if="version.gameVersions.length > 0" v-tooltip="version.gameVersions.join(', ')">{{ gameVersionSummary(version.gameVersions) }}</span><span v-if="version.loaders.length > 0">{{ version.loaders.join(", ") }}</span><span v-if="version.date">{{ formatDate(version.date) }}</span><span v-if="!isZyndexSource(source.id)"><i class="icon-download"></i> {{ n(version.downloads) }}</span></div>
                </div>
                <InstallButton v-if="kind" class="resource-version-install" :style="{'--install-bg': source.color, '--install-fg': source.textColor}" :kind="kind" :source="source.id as SourceId" :project-id="projectId" :title="head.title" :icon-url="head.iconUrl" :instance="targetInstance" :installed="installed" :version-id="version.id" @installed="loadInstalled()"/>
                <button v-else type="button" class="resource-version-install" :style="{'--install-bg': source.color, '--install-fg': source.textColor}" v-tooltip="t('pages.search.results.installSoon')" disabled><i class="icon-download"></i>{{ t("pages.search.results.install") }}</button>
              </div>
              <p v-if="versionsLoading" class="opacity-70 p-1"><i class="icon-refresh-cw resource-spin"></i> {{ t("pages.resource.versions.loading") }}</p>
              <div v-else-if="versionsFailed" class="flex flex-col items-start gap-2 p-1">
                <p class="zyn-text-danger-alt">{{ t("pages.resource.versions.failed", {source: source.name}) }}</p>
                <button type="button" class="zyn-btn compact darker" @click="fetchVersions(!!versions)"><i class="icon-rotate-cw"></i>{{ t("pages.resource.retry") }}</button>
              </div>
              <p v-else-if="versions && matchingVersions.length === 0" class="opacity-70 p-1">{{ t("pages.resource.versions.empty") }}</p>
              <button v-if="!versionsLoading && !versionsFailed && (shownVersions < matchingVersions.length || moreAtSource)" type="button" class="zyn-btn compact darker self-center" @click="showMoreVersions()"><i class="icon-chevron-down"></i>{{ t("pages.resource.versions.more") }}</button>
            </div>
          </Card>
          <div class="resource-side flex flex-col gap-4">
            <Card v-if="details.gameVersions.length > 0">
              <div class="flex flex-col gap-2 p-3">
                <strong>{{ t("pages.resource.gameVersions") }}</strong>
                <div class="resource-chips resource-chips-scroll">
                  <span v-for="version in details.gameVersions" :key="version" class="resource-chip zyn-ov-darker-200 zyn-br-md">{{ version }}</span>
                </div>
              </div>
            </Card>
            <Card v-if="details.loaders.length > 0">
              <div class="flex flex-col gap-2 p-3">
                <strong>{{ t("pages.resource.loaders") }}</strong>
                <div class="resource-chips">
                  <span v-for="loader in details.loaders" :key="loader" class="resource-chip zyn-ov-darker-200 zyn-br-md">{{ loader }}</span>
                </div>
              </div>
            </Card>
            <Card v-if="details.categories.length > 0">
              <div class="flex flex-col gap-2 p-3">
                <strong>{{ t("pages.resource.categories") }}</strong>
                <div class="resource-chips">
                  <span v-for="category in details.categories" :key="category" class="resource-chip zyn-ov-darker-200 zyn-br-md">{{ category }}</span>
                </div>
              </div>
            </Card>
            <Card v-if="details.links.length > 0">
              <div class="flex flex-col gap-2 p-3">
                <strong>{{ t("pages.resource.linksTitle") }}</strong>
                <button v-for="link in details.links" :key="link.url" type="button" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center resource-link" @click="openExternal(link.url)">
                  {{ linkLabel(link) }}<i class="icon-square-arrow-out-up-right"></i>
                </button>
              </div>
            </Card>
            <Card v-if="details.created">
              <div class="flex flex-col gap-2 p-3">
                <strong>{{ t("pages.resource.details") }}</strong>
                <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center"><span>{{ t("pages.resource.created") }}</span><span>{{ formatDate(details.created) }}</span></div>
                <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center"><span>{{ t("pages.resource.updated") }}</span><span>{{ formatDate(details.updated) }}</span></div>
              </div>
            </Card>
          </div>
        </div>
      </template>
    </div>
    <ImageViewer v-if="shownPicture !== null && details" :items="viewerItems" :index="shownPicture" @update:index="(index: number) => shownPicture = index" @close="shownPicture = null"/>
  </div>
</template>

<style scoped>
.resource-inner {
  max-width: 72rem;
  margin: 0 auto;
}

.resource-icon {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 6rem;
  height: 6rem;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
  font-size: 2.5rem;
}

.resource-icon img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.resource-title {
  font-size: 1.5rem;
  font-weight: 700;
  line-height: 1.2;
}

.resource-stats {
  font-size: 0.85rem;
  opacity: 0.85;
}

.resource-badge {
  padding: 0 0.5rem;
  border: 1px solid var(--badge-color);
  border-radius: 999px;
  background: transparent;
  color: var(--badge-color);
  font-size: 0.7rem;
  font-weight: 600;
  line-height: calc(1.25rem - 2px);
  cursor: pointer;
  transition: var(--zyn-transition);
}

.resource-badge:hover {
  background: color-mix(in srgb, var(--badge-color) 20%, transparent);
}

.resource-badge.active {
  background: var(--badge-color);
  color: var(--badge-text);
  cursor: default;
}

.resource-select {
  height: 2rem;
  border: none;
  min-width: 10rem;
}

.resource-version {
  font-size: 0.85rem;
}

.resource-version-type {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 1.25rem;
  height: 1.25rem;
  border-radius: calc(0.625 * var(--zyn-br, 1rem));
  font-size: 0.7rem;
  font-weight: 700;
  color: #fff;
  background: #1bab4f;
}

.resource-version-type.beta {
  background: #c98a11;
}

.resource-version-type.alpha {
  background: #c9372c;
}

.resource-version-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.resource-version-number {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 0.75rem;
  opacity: 0.6;
}

.resource-version-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.75rem;
  font-size: 0.75rem;
  opacity: 0.7;
}

.resource-version-install,
.resource-version :deep(.resource-version-install) {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  height: 1.5rem;
  padding: 0 0.5rem;
  border: none;
  border-radius: calc(0.625 * var(--zyn-br, 1rem));
  background: var(--install-bg);
  color: var(--install-fg);
  font-size: 0.75rem;
  font-weight: 600;
  white-space: nowrap;
}

.resource-version :deep(.resource-version-install) {
  cursor: pointer;
  transition: filter 0.15s ease, background-color 0.15s ease;
}

.resource-version :deep(.resource-version-install:hover:not(:disabled)) {
  filter: brightness(1.2);
}

.resource-version-install:disabled,
.resource-version :deep(.resource-version-install:disabled) {
  opacity: 0.55;
  cursor: not-allowed;
}

.resource-actions {
  flex: 0 0 auto;
  align-self: flex-start;
}

.resource-actions :deep(.resource-install) {
  background: var(--install-bg) !important;
  color: var(--install-fg) !important;
  font-weight: 600;
}

.resource-actions :deep(.resource-install:hover:not(:disabled)) {
  filter: brightness(1.2);
}

.resource-actions :deep(.resource-install.install-button-done) {
  background: var(--zyn-ov-darker-200) !important;
  color: inherit !important;
  opacity: 1 !important;
}

.resource-actions :deep(.resource-install.install-button-done:hover) {
  background: var(--zyn-ov-brighter-200) !important;
  filter: none;
}

.resource-install:disabled,
.resource-actions :deep(.resource-install:disabled) {
  background: var(--install-bg) !important;
  color: var(--install-fg) !important;
  opacity: 0.55 !important;
  cursor: not-allowed;
}

.resource-columns {
  align-items: flex-start;
}

.resource-body {
  flex: 1 1 0;
  min-width: 0;
}

.resource-side {
  flex: 0 0 18rem;
  width: 18rem;
}

.resource-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem;
}

.resource-chips-scroll {
  max-height: 10rem;
  overflow-y: auto;
}

.resource-spin {
  display: inline-block;
  animation: resource-spin 1s linear infinite;
}

@keyframes resource-spin {
  to {
    transform: rotate(360deg);
  }
}

.resource-chip {
  padding: 0.1rem 0.5rem;
  font-size: 0.8rem;
}

.resource-link {
  cursor: pointer;
  text-align: left;
}

.resource-link:hover {
  background: var(--zyn-ov-darker-300, var(--zyn-ov-darker-200));
}

.resource-dependency {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  width: 100%;
  padding: 0.4rem 0.6rem;
  cursor: pointer;
  transition: background-color 0.15s ease;
}

div.resource-dependency {
  cursor: default;
}

button.resource-dependency:hover {
  background: var(--zyn-ov-darker-300, var(--zyn-ov-darker-200));
}

.resource-dependency-icon {
  width: 2.25rem;
  height: 2.25rem;
  flex: none;
  object-fit: cover;
}

.resource-dependency-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--zyn-ov-darker-200);
}

@media (max-width: 52rem) {
  .resource-columns {
    flex-direction: column;
  }

  .resource-side {
    flex-basis: auto;
    width: 100%;
  }
}
</style>
