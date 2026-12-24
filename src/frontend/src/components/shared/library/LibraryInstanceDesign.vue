<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {IpcError} from "../../../assets/zyneon/scripts";
import {
  chooseInstanceImage,
  INSTANCE_IMAGE_KINDS,
  type InstanceImageKind,
  removeInstanceImage,
  updateInstance,
  useInstanceImages,
  useInstances
} from "../../../assets/zyneon/scripts/instances";

const props = defineProps<{
  /** The id of the instance whose pictures are edited. */
  instance: string;
}>();

const {t} = useI18n();
const {instances} = useInstances();

/** The instance, `undefined` while the list doesn't contain it. */
const selected = computed(() => instances.value.find(entry => entry.id === props.instance));

/** The pictures shown now: chosen in the app, otherwise from the metadata. */
const images = useInstanceImages(() => selected.value);

/** The icon of each kind of picture. */
const ICONS: Record<InstanceImageKind, string> = {
  icon: "icon-square-round-corner",
  logo: "icon-type",
  thumbnail: "icon-gallery-thumbnails",
  background: "icon-image"
};

/** The address field of the style for each kind of picture. */
const URL_FIELDS = {
  icon: "iconUrl",
  logo: "logoUrl",
  thumbnail: "thumbnailUrl",
  background: "backgroundUrl"
} as const;

/** The key of the error shown above the cards, `null` without an error. */
const error = ref<string | null>(null);

/** The message of the backend for the last error. */
const errorDetail = ref("");

/** `true` while a change is saved or the file dialog is open. */
const busy = ref(false);

/** `true` if the instance may not be changed, see its "Editable" setting. */
const locked = computed(() => selected.value?.editable === false);

/** Counts failed saves; the form is drawn again then, so the fields show the saved values. */
const revision = ref(0);

watch(() => props.instance, () => {
  error.value = null;
});

/**
 * Runs a change and shows an error if it fails.
 *
 * @param action the change
 */
async function run(action: () => Promise<unknown>) {
  if (busy.value) return;
  busy.value = true;
  error.value = null;
  try {
    await action();
  } catch (reason) {
    error.value = "pages.library.instance.design.error";
    errorDetail.value = reason instanceof IpcError ? reason.message : "";
    revision.value++;
  } finally {
    busy.value = false;
  }
}

/**
 * @param kind a kind of picture
 * @returns `true` if a picture of that kind was chosen in the app
 */
function isLocal(kind: InstanceImageKind): boolean {
  return selected.value?.localStyle?.[kind] !== undefined;
}

/**
 * @param kind a kind of picture
 * @returns the address of that picture in the metadata, empty if there is none
 */
function styleUrl(kind: InstanceImageKind): string {
  return selected.value?.style?.[URL_FIELDS[kind]] ?? "";
}

/** Lets the user choose a picture file. */
function choose(kind: InstanceImageKind) {
  void run(() => chooseInstanceImage(props.instance, kind));
}

/** Removes the picture file chosen in the app. */
function removeLocal(kind: InstanceImageKind) {
  void run(() => removeInstanceImage(props.instance, kind));
}

/**
 * Saves the address of a picture, empty removes it.
 *
 * @param kind  the kind of picture
 * @param event the change event of the input
 */
function saveUrl(kind: InstanceImageKind, event: Event) {
  const value = (event.target as HTMLInputElement).value.trim();
  if (value === styleUrl(kind)) return;
  void run(() => updateInstance(props.instance, {style: {[URL_FIELDS[kind]]: value === "" ? null : value}}));
}
</script>

<template>
  <div v-if="selected" :key="revision" class="p-4 flex flex-col gap-4 w-full">
    <p v-if="locked" class="px-3 py-2 text-sm zyn-br-md locked-notice" role="status">
      <i class="icon-lock"></i> {{ t('pages.library.instance.edit.locked') }}
    </p>
    <p v-if="error" class="px-3 py-2 text-sm zyn-foreground-alt zyn-bg-danger zyn-br-md" role="alert">
      {{ t(error) }}<span v-if="errorDetail"> ({{ errorDetail }})</span>
    </p>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-palette flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.library.instance.design.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.library.instance.design.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div v-for="(kind, index) in INSTANCE_IMAGE_KINDS" :key="kind" class="flex flex-col gap-2 py-3" :class="{'border-b': index < INSTANCE_IMAGE_KINDS.length - 1}">
            <div class="flex gap-3 items-center">
              <div class="preview zyn-br-md shrink-0 flex justify-center items-center" :class="'preview-' + kind">
                <img v-if="images[kind]" :src="images[kind]!" :alt="t('pages.library.instance.design.kinds.' + kind + '.title')">
                <i v-else class="opacity-50" :class="ICONS[kind]"></i>
              </div>
              <p class="grow min-w-0">
                <span class="text-base">{{ t('pages.library.instance.design.kinds.' + kind + '.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.library.instance.design.kinds.' + kind + '.description') }}</span><br>
                <span v-if="isLocal(kind)" class="opacity-75"><i class="icon-hard-drive"></i> {{ t('pages.library.instance.design.local') }}</span>
              </p>
              <div class="flex items-center gap-2 shrink-0">
                <button v-if="isLocal(kind)" class="zyn-btn compact hover-danger" :disabled="busy || locked" @click="removeLocal(kind)">
                  <i class="icon-x"></i>
                  <span>{{ t('pages.library.instance.design.remove') }}</span>
                </button>
                <button class="zyn-btn compact" :disabled="busy || locked" @click="choose(kind)">
                  <i class="icon-folder-open"></i>
                  <span>{{ t('pages.library.instance.design.choose') }}</span>
                </button>
              </div>
            </div>
            <div class="flex items-center gap-2">
              <span class="opacity-50 shrink-0">{{ t('pages.library.instance.design.url') }}</span>
              <input class="zyn-input compact shadowless grow" type="url" placeholder="https://" maxlength="2048" :value="styleUrl(kind)" :disabled="busy || locked" @change="saveUrl(kind, $event)">
            </div>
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

.preview {
  width: 4rem;
  height: 4rem;
  overflow: hidden;
  background: var(--zyn-ov-brighter-200);
  font-size: 1.5rem;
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
  width: 7rem;
}
</style>
