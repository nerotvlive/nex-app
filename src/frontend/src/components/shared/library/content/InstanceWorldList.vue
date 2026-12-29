<script setup lang="ts">
import {computed, inject, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {useRouter} from "vue-router";
import {INSTANCE_SEARCH} from "../../../../assets/zyneon/scripts/instances";
import {openTab} from "../../../../assets/zyneon/scripts/tabs";
import {chooseContent, deleteContent, formatSize, listWorlds, openContentFolder, worldIcon, type ContentAdded, type ContentWorld, contentChange} from "../../../../assets/zyneon/scripts/content";
import ContentConfirmDialog from "./ContentConfirmDialog.vue";
import JoinButton from "./JoinButton.vue";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
}>();

const {t, d} = useI18n();
const router = useRouter();
/** Opens the search inside the instance view, missing outside of it. */
const openSearch = inject(INSTANCE_SEARCH, undefined);

/**
 * Opens the search for worlds for this instance. No version is preset: a world for an older version fits too,
 * Minecraft upgrades it when it opens it.
 */
const browse = (): void => {
  if (openSearch) {
    openSearch("world", []);
    return;
  }
  const query = new URLSearchParams({category: "world", instance: props.instance});
  void router.push(openTab(`/search?${query.toString()}`).path);
};

/** The worlds, `null` until they are loaded. */
const worlds = ref<ContentWorld[] | null>(null);
/** The filter text. */
const filter = ref("");
/** `true` while worlds are added. */
const adding = ref(false);
/** The world that is about to be deleted. */
const deleting = ref<ContentWorld | null>(null);
/** The last message for the user. */
const notice = ref<{ text: string; error: boolean } | null>(null);
/** The icons of the worlds, by folder. */
const icons = ref<Record<string, string | null>>({});
/** Counts the loads, so a late answer is dropped. */
let generation = 0;

/** @returns the worlds that match the filter */
const shown = computed<ContentWorld[]>(() => {
  const text: string = filter.value.trim().toLowerCase();
  if (!text) return worlds.value ?? [];
  return (worlds.value ?? []).filter((world: ContentWorld) => world.name.toLowerCase().includes(text) || world.folder.toLowerCase().includes(text));
});

/** Loads the worlds and their icons. */
const load = async (): Promise<void> => {
  const round: number = ++generation;
  try {
    const loaded: ContentWorld[] = await listWorlds(props.instance);
    if (round !== generation) return;
    worlds.value = loaded;
    for (const world of loaded) {
      if (world.icon && !(world.folder in icons.value)) {
        icons.value = {...icons.value, [world.folder]: null};
        void worldIcon(props.instance, world.folder).then((icon: string | null) => icons.value = {...icons.value, [world.folder]: icon});
      }
    }
  } catch {
    if (round === generation) notice.value = {text: t("pages.library.instance.content.loadError"), error: true};
  }
};

/**
 * @param world a world
 * @returns game mode, version and last played date, joined for the second line
 */
const details = (world: ContentWorld): string => {
  const mode: string = world.gameMode ? t("pages.library.instance.content.gameModes." + world.gameMode) : "";
  const hardcore: string = world.hardcore ? t("pages.library.instance.content.hardcore") : "";
  const played: string = world.lastPlayed > 0 ? d(new Date(world.lastPlayed), {year: "numeric", month: "short", day: "numeric"}) : "";
  return [hardcore || mode, world.version, played, world.folder].filter((value: string | null) => value).join(" · ");
};

/**
 * @param added what adding did
 */
const reportAdded = async (added: ContentAdded | null): Promise<void> => {
  if (!added) return;
  if (added.rejected.length > 0) {
    notice.value = {text: t("pages.library.instance.content.rejected", {names: added.rejected.join(", ")}), error: true};
  } else if (added.added.length > 0) {
    notice.value = {text: t("pages.library.instance.content.added", {count: added.added.length}), error: false};
  }
  await load();
};

/** Lets the user pick world archives. */
const addWorlds = async (): Promise<void> => {
  adding.value = true;
  try {
    await reportAdded(await chooseContent(props.instance, "worlds"));
  } catch {
    notice.value = {text: t("pages.library.instance.content.actionError"), error: true};
  } finally {
    adding.value = false;
  }
};

/** Deletes the world that was confirmed. */
const remove = async (): Promise<void> => {
  const world: ContentWorld | null = deleting.value;
  deleting.value = null;
  if (!world) return;
  try {
    const failed: string[] = await deleteContent(props.instance, "worlds", [world.folder]);
    if (failed.length > 0) notice.value = {text: t("pages.library.instance.content.inUse"), error: true};
  } catch {
    notice.value = {text: t("pages.library.instance.content.actionError"), error: true};
  }
  await load();
};

/** Reloads when the window gets the focus. */
const onFocus = (): void => void load();

/** Reloads at once when the app changed the files of this instance, for example after an install. */
watch(contentChange, (change) => {
  if (change.instance === props.instance) void load();
});

onMounted(() => {
  window.addEventListener("focus", onFocus);
});

onBeforeUnmount(() => {
  window.removeEventListener("focus", onFocus);
});

watch(() => props.instance, () => {
  worlds.value = null;
  icons.value = {};
  notice.value = null;
  void load();
}, {immediate: true});
</script>

<template>
  <div class="flex flex-col gap-2">
    <div class="flex flex-wrap items-center gap-2">
      <input v-model="filter" type="search" class="zyn-input world-filter" :placeholder="t('pages.library.instance.content.filter')">
      <span class="text-xs opacity-50 grow">{{ t('pages.library.instance.content.worldCount', {count: worlds?.length ?? 0}) }}</span>
      <button type="button" class="zyn-btn compact accent" v-tooltip="t('pages.library.instance.content.browseWorlds')" @click="browse"><i class="icon-search"></i>{{ t('pages.library.instance.content.browse') }}</button>
      <button type="button" class="zyn-btn compact darker" :disabled="adding" @click="addWorlds"><i class="icon-file-archive"></i>{{ t('pages.library.instance.content.addWorld') }}</button>
      <button type="button" class="zyn-btn compact darker" v-tooltip="t('pages.library.instance.content.openFolder')" @click="openContentFolder(instance, 'worlds')"><i class="icon-folder-open"></i></button>
    </div>
    <p v-if="notice" class="text-xs" :class="notice.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ notice.text }}</p>
    <div v-if="!worlds" class="flex justify-center p-6 opacity-50"><i class="icon-refresh-cw world-spin text-xl"></i></div>
    <div v-else-if="worlds.length === 0" class="flex flex-col items-center gap-2 p-6 text-center opacity-50">
      <i class="icon-map text-3xl"></i>
      <span>{{ t('pages.library.instance.content.empty.worlds') }}</span>
    </div>
    <div v-else class="flex flex-col gap-1">
      <div v-for="world in shown" :key="world.folder" class="world-row zyn-br-md">
        <div class="world-icon zyn-br-md">
          <img v-if="icons[world.folder]" :src="icons[world.folder]!" alt="" draggable="false">
          <i v-else class="icon-map"></i>
        </div>
        <div class="flex flex-col grow min-w-0">
          <strong class="world-name">{{ world.name }}</strong>
          <span class="world-details">{{ details(world) }}</span>
        </div>
        <span class="world-size">{{ formatSize(world.size) }}</span>
        <JoinButton :instance="instance" :world="world.folder"/>
        <button type="button" class="zyn-btn compact transparent hover-danger" v-tooltip="t('pages.library.instance.content.delete')" @click="deleting = world"><i class="icon-trash-2"></i></button>
      </div>
      <p v-if="shown.length === 0" class="text-sm opacity-50 p-2">{{ t('pages.library.instance.content.noMatch') }}</p>
    </div>
    <ContentConfirmDialog v-if="deleting" :title="t('pages.library.instance.content.deleteWorldTitle')" :message="t('pages.library.instance.content.deleteWorldConfirm', {name: deleting.name})" :confirm="t('pages.library.instance.content.delete')" @close="deleting = null" @confirm="remove"/>
  </div>
</template>

<style scoped>
.world-filter {
  width: 14rem;
  max-width: 100%;
}

.world-row:hover {
  background: var(--zyn-ov-brighter-200);
}

.world-row {
  background: var(--zyn-ov-brighter-100);
  display: flex;
  align-items: center;
  gap: 0.75rem;
  padding: 0.5rem 0.75rem;
}

.world-icon {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 2.5rem;
  height: 2.5rem;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
}

.world-icon img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  image-rendering: pixelated;
}

.world-name,
.world-details {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.world-details {
  font-size: 0.75rem;
  opacity: 0.5;
}

.world-size {
  flex: 0 0 auto;
  font-size: 0.75rem;
  opacity: 0.5;
}

.world-spin {
  display: inline-block;
  animation: world-spin 1s linear infinite;
}

@keyframes world-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
