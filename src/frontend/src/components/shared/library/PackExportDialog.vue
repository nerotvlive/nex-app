<script setup lang="ts">
import {computed, onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {formatSize} from "../../../assets/zyneon/scripts/content";
import {exportRequest, runExport} from "../../../assets/zyneon/scripts/instanceMenu";
import {exportEntries} from "../../../assets/zyneon/scripts/packs";
import {choose, exportSelection, type ExportNode, type ExportRow, isChosen, isPartial, toNodes, visibleRows} from "../../../assets/zyneon/scripts/exportTree";

const {t} = useI18n();

/** The files and folders of the game directory, `null` while loading. */
const nodes = ref<ExportNode[] | null>(null);

/** What the user switched on or off, by path; everything else follows its folder or the default. */
const choices = ref<Map<string, boolean>>(new Map());

/** The paths of the opened folders. */
const open = ref<Set<string>>(new Set());

/** The paths of the folders that are being loaded. */
const loading = ref<Set<string>>(new Set());

/** `true` if a list couldn't be loaded. */
const failed = ref(false);

/** The rows to show. */
const rows = computed<ExportRow[]>(() => visibleRows(nodes.value ?? [], open.value, choices.value));

/** What goes into the pack and its size. */
const selection = computed(() => exportSelection(nodes.value ?? [], choices.value));

onMounted(async () => {
  const request = exportRequest.value;
  if (!request) return;
  try {
    nodes.value = toNodes(await exportEntries(request.instance.id, request.format), "");
  } catch {
    failed.value = true;
    nodes.value = [];
  }
});

/**
 * Opens or closes a folder, its content is loaded the first time.
 *
 * @param node the folder
 */
async function toggleOpen(node: ExportNode) {
  const request = exportRequest.value;
  if (!request || !node.folder) return;
  const next = new Set(open.value);
  if (next.has(node.path)) {
    next.delete(node.path);
    open.value = next;
    return;
  }
  if (node.children === null) {
    loading.value = new Set(loading.value).add(node.path);
    try {
      node.children = toNodes(await exportEntries(request.instance.id, request.format, node.path), node.path);
    } catch {
      failed.value = true;
      return;
    } finally {
      const done = new Set(loading.value);
      done.delete(node.path);
      loading.value = done;
    }
  }
  next.add(node.path);
  open.value = next;
}

/**
 * @param row     a row
 * @param checked `true` to put its file or folder into the pack
 */
function toggle(row: ExportRow, checked: boolean) {
  choices.value = choose(choices.value, row.node.path, checked);
}

/** Closes the dialog and writes the pack. */
function confirm() {
  const request = exportRequest.value;
  exportRequest.value = null;
  if (request) void runExport(request.instance, request.format, selection.value.paths);
}
</script>

<template>
  <ModalDialog v-if="exportRequest" icon="bi bi-box-arrow-up" :title="t('pages.library.menu.instance.exportTitle', {name: exportRequest.instance.name})" width="min(36rem, 94vw)" :draggable="false" close-on-backdrop fixed @close="exportRequest = null">
    <div class="flex flex-col gap-2 py-2">
      <p class="text-sm opacity-70">{{ t("pages.library.menu.instance.exportHint") }}</p>
      <p v-if="failed" class="text-sm zyn-text-danger-alt">{{ t("pages.library.menu.instance.exportListFailed") }}</p>
      <div v-if="nodes === null" class="flex justify-center p-4 opacity-50"><i class="bi bi-arrow-repeat text-xl"></i></div>
      <div v-else class="export-list flex flex-col gap-1">
        <div v-for="row in rows" :key="row.node.path" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2" :style="{marginLeft: row.depth * 1.25 + 'rem'}">
          <span class="flex items-center gap-1 min-w-0">
            <button v-if="row.node.folder" type="button" class="zyn-btn compact transparent export-toggle" :aria-expanded="open.has(row.node.path)" v-tooltip="t(open.has(row.node.path) ? 'pages.library.menu.instance.exportCollapse' : 'pages.library.menu.instance.exportExpand')" @click="toggleOpen(row.node)"><i class="bi" :class="loading.has(row.node.path) ? 'bi-arrow-repeat' : open.has(row.node.path) ? 'bi-chevron-down' : 'bi-chevron-right'"></i></button>
            <span v-else class="export-toggle"></span>
            <i class="bi" :class="row.node.folder ? 'bi-folder' : 'bi-file-earmark'"></i>
            <span class="truncate">{{ row.node.name }}</span>
            <span v-if="isPartial(row.node, row.inherited, choices)" class="text-xs opacity-50 shrink-0">{{ t("pages.library.menu.instance.exportPartial") }}</span>
          </span>
          <span class="flex items-center gap-3 shrink-0"><span class="text-xs opacity-50 tabular-nums">{{ formatSize(row.node.size) }}</span><input type="checkbox" class="zyn-switch" :aria-label="row.node.name" :checked="isChosen(row.node, row.inherited, choices)" @change="toggle(row, ($event.target as HTMLInputElement).checked)"></span>
        </div>
      </div>
    </div>
    <template #footer>
      <div class="flex items-center justify-between gap-2 w-full">
        <span class="text-xs opacity-60">{{ t("pages.library.menu.instance.exportSize", {size: formatSize(selection.size)}) }}</span>
        <div class="flex gap-2">
          <button type="button" class="zyn-btn compact transparent" @click="exportRequest = null">{{ t("pages.library.home.cancel") }}</button>
          <button type="button" class="zyn-btn compact accent" :disabled="nodes === null" @click="confirm"><i class="bi bi-box-arrow-up"></i>{{ t("pages.library.menu.instance.exportConfirm") }}</button>
        </div>
      </div>
    </template>
  </ModalDialog>
</template>

<style scoped>
.export-list {
  max-height: min(24rem, 55vh);
  overflow-y: auto;
}

.export-toggle {
  width: 1.5rem;
  flex-shrink: 0;
  display: inline-flex;
  justify-content: center;
}
</style>
