<script setup lang="ts">
import {ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {deleteRequest} from "../../../assets/zyneon/scripts/instanceMenu";
import {useInstances} from "../../../assets/zyneon/scripts/instances";
import {repairInstance} from "../../../assets/zyneon/scripts/packs";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
}>();

const emit = defineEmits<{
  /** Files of the pack still have to be downloaded by hand after a repair. */
  repaired: [];
}>();

const {t} = useI18n();
const {instances} = useInstances();

/** `true` while the instance is repaired. */
const repairing = ref(false);
/** The outcome of the last action, `null` before one. */
const message = ref<{ text: string; error: boolean } | null>(null);

watch(() => props.instance, () => {
  message.value = null;
});

/** Opens the dialog of the library page that asks before the instance is deleted. */
function remove() {
  const instance = instances.value.find(entry => entry.id === props.instance);
  if (instance) deleteRequest.value = instance;
}

/** Downloads the files of the pack and the game again. */
async function repair() {
  if (repairing.value) return;
  repairing.value = true;
  message.value = null;
  try {
    const blocked = await repairInstance(props.instance);
    message.value = {text: blocked.length > 0 ? t("pages.library.instance.danger.repairedBlocked", blocked.length) : t("pages.library.instance.danger.repaired"), error: false};
    emit("repaired");
  } catch (reason) {
    const running: boolean = reason instanceof IpcError && reason.status === 409;
    message.value = {text: t(running ? "pages.library.instance.danger.repairBusy" : "pages.library.instance.danger.repairError"), error: true};
  } finally {
    repairing.value = false;
  }
}
</script>

<template>
  <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col gap-2 p-4">
      <div class="flex gap-4 items-center">
        <i class="icon-octagon-alert flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-danger-trans"></i>
        <span class="font-bold grow">{{ t('pages.library.instance.danger.title') }}</span>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3">
        <span class="flex flex-col min-w-0"><span>{{ t('pages.library.instance.danger.repair') }}</span><span class="text-xs opacity-50">{{ t('pages.library.instance.danger.repairHint') }}</span></span>
        <button type="button" class="zyn-btn compact darker shrink-0" :disabled="repairing" @click="repair"><i :class="repairing ? 'icon-refresh-cw danger-spin' : 'icon-wrench'"></i>{{ t('pages.library.instance.danger.repairButton') }}</button>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3">
        <span class="flex flex-col min-w-0"><span>{{ t('pages.library.instance.delete') }}</span><span class="text-xs opacity-50">{{ t('pages.library.instance.danger.deleteHint') }}</span></span>
        <button type="button" class="zyn-btn compact hover-danger shrink-0" @click="remove"><i class="icon-trash-2"></i>{{ t('pages.library.instance.danger.deleteButton') }}</button>
      </div>
      <p v-if="message" class="text-sm px-1" :class="message.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ message.text }}</p>
    </div>
  </Card>
</template>

<style scoped>
.danger-spin {
  display: inline-block;
  animation: danger-spin 1s linear infinite;
}

@keyframes danger-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
