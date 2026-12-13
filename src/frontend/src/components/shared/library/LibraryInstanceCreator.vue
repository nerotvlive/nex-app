<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {
  createInstance,
  gameVersions,
  loaderNames,
  type GameVersion,
  type LocalInstance,
  type ModLoader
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
}>();

const {t} = useI18n();

const loaders: ModLoader[] = ["VANILLA", "FABRIC", "FORGE", "NEOFORGE", "QUILT"];

const name = ref("");
const version = ref("");
const modloader = ref<ModLoader>(props.modLoader);
const versionType = ref(props.versionType);
const minecraftVersion = ref("");

const versions = ref<GameVersion[]>([]);
const loadingVersions = ref(false);
const versionsFailed = ref(false);
const creating = ref(false);
const createFailed = ref(false);

/** Counts the version requests, so an old answer can't replace the list of a newer loader. */
let request = 0;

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

/** Keeps the chosen version if it is still in the list, otherwise picks the newest one. */
function selectFirstVersion() {
  const available = filteredVersions.value;
  if (available.some(entry => entry.id === minecraftVersion.value)) return;
  minecraftVersion.value = available[0]?.id ?? "";
}

async function create() {
  if (!canCreate.value) return;
  creating.value = true;
  createFailed.value = false;
  try {
    const instance = await createInstance({
      name: name.value.trim() || t("pages.library.instance.creator.defaultName"),
      version: version.value.trim() || formatShortDate(new Date()),
      minecraftVersion: minecraftVersion.value,
      loader: modloader.value
    });
    emit("created", instance);
  } catch {
    createFailed.value = true;
  } finally {
    creating.value = false;
  }
}

watch(modloader, loadVersions, {immediate: true});
watch(filteredVersions, selectFirstVersion);
</script>

<template>
  <div class="settings flex flex-col gap-3">
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex gap-4 p-4">
        <div class="icon w-24 h-24 shrink-0 zyn-br flex justify-center items-center text-3xl"
             v-tooltip="t('pages.library.instance.creator.icon')">
          <i class="bi bi-image opacity-50"></i>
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
            <label for="creator-minecraft-version" class="text-sm opacity-50 whitespace-nowrap">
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
        </div>
      </div>
    </Card>
    <p v-if="versionsFailed" class="px-1 text-sm zyn-text-danger-alt" role="alert">
      {{ t('pages.library.instance.creator.versionsError') }}
    </p>
    <p v-if="createFailed" class="px-1 text-sm zyn-text-danger-alt" role="alert">
      {{ t('pages.library.instance.creator.error') }}
    </p>
    <div class="flex justify-between gap-2">
      <div class="flex gap-2">
        <button class="zyn-btn compact">
          <i class="bi bi-search"/>
          <span>{{ t("pages.discover.title") }}</span>
        </button>
        <button class="zyn-btn transparent compact">
          <i class="bi bi-arrow-down-square"/>
          <span>{{ t("pages.library.instance.creator.import") }}</span>
        </button>
      </div>
      <button class="zyn-btn accent compact" :disabled="!canCreate" @click="create">
        <i class="bi bi-plus-lg"/>
        <span>{{ t("pages.library.instance.creator.create") }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.icon {
  background: var(--zyn-ov-brighter-200);
}
</style>
