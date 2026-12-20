<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import MarkdownView from "../desktopelements/MarkdownView.vue";
import LibraryTabs from "./LibraryTabs.vue";
import {instanceAbout, type InstanceAbout} from "../../../assets/zyneon/scripts/instances";

const props = defineProps<{
  /** The id of the instance whose contents are shown. */
  instance: string;
}>();

const {t} = useI18n();

/** The tabs of the contents, in the order they are shown. */
const TABS = [
  {id: "about", icon: "bi-text-paragraph"},
  {id: "mods", icon: "bi-code-slash"},
  {id: "worlds", icon: "bi-map"},
  {id: "servers", icon: "bi-server"},
  {id: "resourcepacks", icon: "bi-brush"},
  {id: "shaders", icon: "bi-cloud-fog2"},
  {id: "gallery", icon: "bi-image"}
] as const;

/** The id of a tab of the contents. */
type ContentsTab = typeof TABS[number]["id"];

/** The tab that is shown. */
const tab = ref<ContentsTab>("about");

/** The tabs with their translated names, for the tab bar. */
const tabItems = computed(() => TABS.map(entry => ({...entry, label: t('pages.library.instance.contents.' + entry.id)})));

/** The description shown in the about tab, `null` until it is loaded. */
const about = ref<InstanceAbout | null>(null);
const aboutFailed = ref(false);

/** Counts the requests, so a newer request wins over an older one that ends later. */
let aboutRequest = 0;

/** Loads the description of the instance. */
async function loadAbout() {
  const request = ++aboutRequest;
  try {
    const loadedAbout = await instanceAbout(props.instance);
    if (request === aboutRequest) {
      about.value = loadedAbout;
      aboutFailed.value = false;
    }
  } catch {
    if (request === aboutRequest) {
      aboutFailed.value = true;
    }
  }
}

watch(() => props.instance, () => {
  tab.value = "about";
  about.value = null;
  aboutFailed.value = false;
  void loadAbout();
}, {immediate: true});

watch(tab, now => {
  if (now === "about") {
    void loadAbout();
  }
});
</script>

<template>
  <div class="library-contents flex flex-col flex-1 min-h-0">
    <LibraryTabs v-model="tab" :tabs="tabItems"/>

    <div v-if="tab === 'about'" class="library-tab-panel library-about p-4" role="tabpanel">
      <p v-if="aboutFailed" class="text-sm zyn-text-danger-alt" role="alert">{{ t('pages.library.instance.aboutError') }}</p>
      <MarkdownView v-else-if="about && about.source !== 'none'" :source="about.markdown"/>
      <p v-else-if="about" class="text-sm opacity-50">{{ t('pages.library.instance.noAbout') }}</p>
    </div>

    <div v-else class="library-tab-panel p-4" role="tabpanel">
      <div class="flex flex-col gap-2 p-4 w-full text-center justify-center items-center opacity-50">
        <i class="bi text-3xl" :class="TABS.find(entry => entry.id === tab)?.icon"/>
        <span>{{ t('pages.library.instance.contents.wip') }}</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.library-tab-panel {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
}
</style>
