<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {deleteRequest} from "../../../assets/zyneon/scripts/instanceMenu";
import {deleteInstance, useInstanceStates} from "../../../assets/zyneon/scripts/instances";

const emit = defineEmits<{
  /** The instance with this id was deleted. */
  deleted: [id: string];
}>();

const {t} = useI18n();
const {states} = useInstanceStates();

/** `true` while the instance is deleted. */
const deleting = ref(false);

/** `true` if deleting failed. */
const failed = ref(false);

/** `true` while the instance runs or is being prepared, it can't be deleted then. */
const busy = computed(() => {
  const instance = deleteRequest.value;
  if (!instance) return false;
  const state = states.value[instance.id];
  return state === "RUNNING" || state === "PREPARING" || state === "UPDATING";
});

/** Closes the dialog, not while the instance is deleted. */
function close() {
  if (!deleting.value) deleteRequest.value = null;
}

/** Deletes the instance and closes the dialog, or shows that it failed. */
async function confirm() {
  const instance = deleteRequest.value;
  if (!instance || deleting.value || busy.value) return;
  deleting.value = true;
  failed.value = false;
  try {
    await deleteInstance(instance.id);
    deleteRequest.value = null;
    emit("deleted", instance.id);
  } catch {
    failed.value = true;
  } finally {
    deleting.value = false;
  }
}
</script>

<template>
  <ModalDialog v-if="deleteRequest" icon="icon-triangle-alert" :title="t('pages.library.instance.delete')" width="min(28rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="close">
    <div class="flex flex-col gap-2 py-2">
      <p>{{ t("pages.library.menu.instance.deleteText", {name: deleteRequest.name}) }}</p>
      <p v-if="busy" class="text-sm zyn-text-danger-alt" role="status">{{ t("pages.library.menu.instance.deleteRunning") }}</p>
      <p v-if="failed" class="text-sm zyn-text-danger-alt" role="alert">{{ t("pages.library.instance.deleteError") }}</p>
    </div>
    <template #footer>
      <div class="flex justify-end gap-2 w-full">
        <button type="button" class="zyn-btn compact darker" :disabled="deleting" @click="close">{{ t("pages.library.instance.content.cancel") }}</button>
        <button type="button" class="zyn-btn compact danger" :disabled="deleting || busy" @click="confirm"><i :class="deleting ? 'icon-refresh-cw' : 'icon-trash-2'"></i>{{ t("pages.library.instance.danger.deleteButton") }}</button>
      </div>
    </template>
  </ModalDialog>
</template>
