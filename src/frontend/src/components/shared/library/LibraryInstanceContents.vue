<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import MarkdownView from "../desktopelements/MarkdownView.vue";
import LibraryTabs from "./LibraryTabs.vue";
import InstanceContentFiles from "./content/InstanceContentFiles.vue";
import InstanceWorldList from "./content/InstanceWorldList.vue";
import InstanceServerList from "./content/InstanceServerList.vue";
import InstanceGallery from "./content/InstanceGallery.vue";
import {instanceAbout, type InstanceAbout} from "../../../assets/zyneon/scripts/instances";
import {contentsTabOf, setContentsTab, type ContentsTab} from "../../../assets/zyneon/scripts/libraryState";

const props = defineProps<{
  /** The id of the instance whose contents are shown. */
  instance: string;
}>();

const {t} = useI18n();

/** The tabs of the contents with their icons, in the order of `CONTENTS_TABS`. */
const TABS = [
  {id: "about", icon: "icon-text-align-start"},
  {id: "mods", icon: "icon-code-xml"},
  {id: "worlds", icon: "icon-map"},
  {id: "servers", icon: "icon-server"},
  {id: "resourcepacks", icon: "icon-paintbrush"},
  {id: "shaders", icon: "icon-cloud-fog"},
  {id: "gallery", icon: "icon-image"}
] as const;

/** The tab that is shown, remembered per instance; `about` for instances where none was chosen yet. */
const tab = computed<ContentsTab>({
  get: () => contentsTabOf(props.instance),
  set: (value: ContentsTab) => setContentsTab(props.instance, value),
});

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

    <div v-else-if="tab === 'mods' || tab === 'resourcepacks' || tab === 'shaders'" class="library-tab-panel p-4" role="tabpanel">
      <InstanceContentFiles :instance="instance" :kind="tab"/>
    </div>

    <div v-else-if="tab === 'worlds'" class="library-tab-panel p-4" role="tabpanel">
      <InstanceWorldList :instance="instance"/>
    </div>

    <div v-else-if="tab === 'servers'" class="library-tab-panel p-4" role="tabpanel">
      <InstanceServerList :instance="instance"/>
    </div>

    <div v-else class="library-tab-panel p-4" role="tabpanel">
      <InstanceGallery :instance="instance"/>
    </div>
  </div>
</template>

<style scoped>
.library-tab-panel {
  flex: 1 1 auto;
  min-height: 0;
  min-width: 0;
  overflow-x: hidden;
  overflow-y: auto;
}
</style>
