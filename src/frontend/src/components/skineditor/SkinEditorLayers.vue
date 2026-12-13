<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, ref} from "vue";
import {useI18n} from "vue-i18n";
import type {SkinEditor} from "../../assets/zyneon/scripts/skineditor/editor.ts";
import type {LayerNode} from "../../assets/zyneon/scripts/skineditor/document.ts";
import {BLEND_MODES, type LayerTarget} from "../../assets/zyneon/scripts/skineditor/types.ts";
import SkinEditorLayerThumb from "./SkinEditorLayerThumb.vue";
import {ContextMenu, type ContextMenuEntry} from "../../assets/zyneon/scripts/contextMenu.ts";
import {vContextMenu} from "../../assets/zyneon/scripts/directives/contextMenu.ts";

const props = defineProps<{
  /** The editor whose state is shown and changed. */
  editor: SkinEditor
}>();
const {t} = useI18n();

interface Row {
  node: LayerNode;
  depth: number;
  hiddenByParent: boolean;
}

const targets: { id: LayerTarget, short: string }[] = [
  {id: 'base', short: 'B'},
  {id: 'overlay', short: 'O'},
  {id: 'atlas', short: 'A'}
];

const targetShort = (node: LayerNode) => node.kind === 'layer' ? targets.find(target => target.id === node.target)?.short ?? '' : '';

const rows = computed<Row[]>(() => {
  void props.editor.version;
  const out: Row[] = [];
  const walk = (nodes: LayerNode[], depth: number, hiddenByParent: boolean) => {
    for (const node of nodes) {
      out.push({node, depth, hiddenByParent});
      if (node.kind === 'group' && !node.collapsed) walk(node.children, depth + 1, hiddenByParent || !node.visible);
    }
  };
  walk(props.editor.doc.layers, 0, false);
  return out;
});

const active = computed(() => {
  void props.editor.version;
  return props.editor.activeNode;
});

const activeLayer = computed(() => active.value && active.value.kind === 'layer' ? active.value : null);
const formatSupportsOverlay = computed(() => props.editor.doc.format === 'modern');
const selectedCount = computed(() => {
  void props.editor.version;
  return props.editor.selectedNodes.length;
});
const isSelected = (id: string) => {
  void props.editor.version;
  return props.editor.isNodeSelected(id);
};
const mergeLabel = computed(() => selectedCount.value > 1 ? 'pages.skineditor.layers.mergeSelected' : active.value?.kind === 'group' ? 'pages.skineditor.layers.mergeGroup' : 'pages.skineditor.layers.mergeDown');

const renamingId = ref<string | null>(null);
const renameValue = ref('');
const renameInput = ref<HTMLInputElement[] | HTMLInputElement | null>(null);

const startRename = async (node: LayerNode) => {
  renamingId.value = node.id;
  renameValue.value = node.name;
  await nextTick();
  const input = Array.isArray(renameInput.value) ? renameInput.value[0] : renameInput.value;
  input?.focus();
  input?.select();
};

const commitRename = () => {
  if (renamingId.value && renameValue.value.trim()) {
    props.editor.setNodeProperty(renamingId.value, 'name', renameValue.value.trim());
  }
  renamingId.value = null;
};

/**
 * Selects the row that was right clicked, unless it belongs to the selection already, so the menu acts on it.
 *
 * @param node the layer or group of the row
 */
const selectForMenu = (node: LayerNode) => {
  if (!props.editor.isNodeSelected(node.id)) props.editor.selectNode(node.id);
  else props.editor.activeLayerId = node.id;
};

/**
 * @param node the layer or group that was right clicked
 * @returns the entries of the context menu of the layer list
 */
const layerMenu = (node: LayerNode): ContextMenuEntry[] => {
  const single = selectedCount.value < 2;
  const editor = props.editor;
  return [
    {headingKey: 'pages.skineditor.layers.selectedCount', headingParams: {count: selectedCount.value}, visible: !single},
    {id: 'rename', labelKey: 'pages.skineditor.layers.rename', icon: 'icon-pencil', visible: single, action: () => void startRename(node)},
    {id: 'duplicate', labelKey: 'pages.skineditor.layers.duplicate', icon: 'icon-copy', shortcut: 'Ctrl+J', action: () => editor.duplicateNode(node.id)},
    {id: 'mergeDown', labelKey: mergeLabel.value, icon: 'icon-merge', shortcut: 'Ctrl+E', action: () => editor.mergeDown(node.id)},
    {id: 'clear', labelKey: 'pages.skineditor.layers.clear', icon: 'icon-eraser', action: () => editor.clearLayer(node.id)},
    {
      id: 'clip', labelKey: node.kind === 'layer' && node.clip ? 'pages.skineditor.layers.unclip' : 'pages.skineditor.layers.makeClip', icon: 'icon-corner-down-right',
      shortcut: 'Ctrl+Alt+G', visible: node.kind === 'layer' && single, action: () => editor.toggleClip(node.id)
    },
    {
      id: 'split', labelKey: 'pages.skineditor.layers.split', icon: 'icon-layers-2',
      visible: node.kind === 'layer' && single && node.target === 'atlas', action: () => editor.splitAtlasLayer(node.id)
    },
    {id: 'mergeVisible', labelKey: 'pages.skineditor.layers.mergeVisible', icon: 'icon-layers', shortcut: 'Ctrl+Shift+E', action: () => editor.mergeVisible()},
    {separator: true},
    {id: 'group', labelKey: 'pages.skineditor.layers.group', icon: 'icon-folder-plus', shortcut: 'Ctrl+G', action: () => editor.groupActive()},
    {id: 'ungroup', labelKey: 'pages.skineditor.layers.ungroup', icon: 'icon-folder-open', shortcut: 'Ctrl+Shift+G', visible: node.kind === 'group', action: () => editor.ungroupActive()},
    {id: 'moveUp', labelKey: 'pages.skineditor.layers.moveUp', icon: 'icon-arrow-up', shortcut: 'Ctrl+]', action: () => editor.moveNodeStep(node.id, -1)},
    {id: 'moveDown', labelKey: 'pages.skineditor.layers.moveDown', icon: 'icon-arrow-down', shortcut: 'Ctrl+[', action: () => editor.moveNodeStep(node.id, 1)},
    {separator: true},
    {id: 'delete', labelKey: 'pages.skineditor.layers.delete', icon: 'icon-trash-2', danger: true, action: () => editor.deleteNode(node.id)}
  ];
};

const drag = ref<{ id: string, startY: number, active: boolean, keep: boolean } | null>(null);
const drop = ref<{ id: string, position: 'before' | 'after' | 'inside' } | null>(null);

const onRowPointerDown = (event: PointerEvent, node: LayerNode) => {
  if (event.button !== 0 || renamingId.value) return;
  if (event.ctrlKey || event.metaKey) {
    props.editor.toggleNodeSelection(node.id);
    return;
  }
  if (event.shiftKey) {
    props.editor.selectNodeRange(node.id, rows.value.map(row => row.node.id));
    return;
  }
  const keep = selectedCount.value > 1 && props.editor.isNodeSelected(node.id);
  if (!keep) props.editor.selectNode(node.id);
  drag.value = {id: node.id, startY: event.clientY, active: false, keep};
  window.addEventListener('pointermove', onDragMove);
  window.addEventListener('pointerup', onDragEnd, {once: true});
};

const onDragMove = (event: PointerEvent) => {
  if (!drag.value) return;
  if (!drag.value.active && Math.abs(event.clientY - drag.value.startY) < 5) return;
  drag.value.active = true;
  const element = document.elementFromPoint(event.clientX, event.clientY)?.closest('[data-node-id]') as HTMLElement | null;
  if (!element) {
    drop.value = null;
    return;
  }
  const id = element.dataset.nodeId!;
  const rect = element.getBoundingClientRect();
  const ratio = (event.clientY - rect.top) / rect.height;
  const isGroup = element.dataset.group === 'true';
  const position = isGroup && ratio > 0.3 && ratio < 0.7 ? 'inside' : ratio < 0.5 ? 'before' : 'after';
  drop.value = id === drag.value.id ? null : {id, position};
};

const onDragEnd = () => {
  window.removeEventListener('pointermove', onDragMove);
  if (drag.value?.active && drop.value) props.editor.moveNode(drag.value.id, drop.value.id, drop.value.position);
  else if (drag.value?.keep) props.editor.selectNode(drag.value.id);
  drag.value = null;
  drop.value = null;
};

onBeforeUnmount(() => {
  window.removeEventListener('pointermove', onDragMove);
});

const opacityPercent = computed(() => Math.round((active.value?.opacity ?? 1) * 100));

const setOpacity = (event: Event) => {
  if (!active.value) return;
  props.editor.setSelectedProperty('opacity', Number((event.target as HTMLInputElement).value) / 100, true);
};

const setBlend = (event: Event) => {
  if (!activeLayer.value) return;
  props.editor.setSelectedProperty('blend', (event.target as HTMLSelectElement).value);
};

/**
 * Opens the menu below the badge of a layer to choose where the layer is drawn.
 *
 * @param event the click on the badge
 * @param node  the layer
 */
const openTargetMenu = (event: MouseEvent, node: LayerNode) => {
  if (node.kind !== 'layer') return;
  const anchor = (event.currentTarget as HTMLElement).getBoundingClientRect();
  const entries: ContextMenuEntry[] = [
    {headingKey: 'pages.skineditor.layers.renderTarget'},
    ...targets.map((target): ContextMenuEntry => ({
      id: target.id,
      labelKey: 'pages.skineditor.layers.target.' + target.id,
      title: t('pages.skineditor.layers.target.' + target.id + 'Hint'),
      badge: {text: target.short, className: target.id},
      checked: node.target === target.id,
      action: () => props.editor.setLayerTarget(node.id, target.id)
    }))
  ];
  ContextMenu.openAt(anchor.left, anchor.bottom + 4, entries);
};

const legacyOverlay = (node: LayerNode) => node.kind === 'layer' && node.target === 'overlay' && !formatSupportsOverlay.value;
</script>

<template>
  <section class="skin-editor-panel flex flex-col min-h-0">
    <header class="skin-editor-panel-header">
      <span>{{ t('pages.skineditor.layers.title') }}</span>
      <div class="flex gap-0.5">
        <button class="zyn-icon-btn" v-tooltip="t('pages.skineditor.layers.add') + ' (Ctrl+Shift+N)'" @click="editor.addLayer()"><i class="icon-layers-plus"></i></button>
        <button class="zyn-icon-btn" v-tooltip="t('pages.skineditor.layers.addGroup') + ' (Ctrl+G)'" @click="editor.addGroup()"><i class="icon-folder-plus"></i></button>
        <button class="zyn-icon-btn" :disabled="!active" v-tooltip="t('pages.skineditor.layers.duplicate') + ' (Ctrl+J)'" @click="active && editor.duplicateNode(active.id)"><i class="icon-copy"></i></button>
        <button class="zyn-icon-btn" :disabled="!active" v-tooltip="t(mergeLabel) + ' (Ctrl+E)'" @click="active && editor.mergeDown(active.id)"><i class="icon-merge"></i></button>
        <button class="zyn-icon-btn hover-danger" :disabled="!active" v-tooltip="t('pages.skineditor.layers.delete')" @click="active && editor.deleteNode(active.id)"><i class="icon-trash-2"></i></button>
      </div>
    </header>

    <div v-if="active" class="skin-editor-layer-bar">
      <select class="zyn-select" :disabled="!activeLayer" :value="activeLayer?.blend ?? 'normal'" v-tooltip="t('pages.skineditor.layers.blend')" @change="setBlend">
        <option v-for="mode in BLEND_MODES" :key="mode" :value="mode">{{ t('pages.skineditor.layers.blendModes.' + mode) }}</option>
      </select>
      <label class="skin-editor-layer-opacity" v-tooltip="t('pages.skineditor.layers.opacity')">
        <input type="range" min="0" max="100" :value="opacityPercent" class="zyn-range" @input="setOpacity">
        <span>{{ opacityPercent }}%</span>
      </label>
      <button class="zyn-icon-btn" :class="{'active': activeLayer?.clip}" :disabled="!activeLayer" v-tooltip="t('pages.skineditor.layers.clip') + ' (Ctrl+Alt+G): ' + t('pages.skineditor.layers.clipHint')" @click="editor.toggleClip()"><i class="icon-corner-down-right"></i></button>
    </div>
    <div v-if="selectedCount > 1" class="skin-editor-layer-multi">{{ t('pages.skineditor.layers.selectedCount', {count: selectedCount}) }}</div>

    <div class="skin-editor-layer-list flex flex-col overflow-y-auto">
      <div v-for="row in rows" :key="row.node.id"
           class="skin-editor-layer-row"
           :class="{
             'active': editor.activeLayerId === row.node.id,
             'selected': selectedCount > 1 && isSelected(row.node.id),
             'dimmed': !row.node.visible || row.hiddenByParent,
             'drop-before': drop?.id === row.node.id && drop.position === 'before',
             'drop-after': drop?.id === row.node.id && drop.position === 'after',
             'drop-inside': drop?.id === row.node.id && drop.position === 'inside',
             'dragging': drag?.active && drag.id === row.node.id
           }"
           :data-node-id="row.node.id"
           :data-group="row.node.kind === 'group'"
           :style="{paddingLeft: (0.25 + row.depth * 0.9) + 'rem'}"
           @pointerdown="onRowPointerDown($event, row.node)"
           @contextmenu="selectForMenu(row.node)" v-context-menu="() => layerMenu(row.node)">
        <button class="zyn-icon-btn small" @pointerdown.stop v-tooltip="t('pages.skineditor.layers.visibility')" @click="editor.setNodeProperty(row.node.id, 'visible', !row.node.visible)">
          <i :class="row.node.visible ? 'icon-eye' : 'icon-eye-off'"></i>
        </button>

        <button v-if="row.node.kind === 'group'" class="zyn-icon-btn small" v-tooltip="t('tooltips.toggleGroup')" @pointerdown.stop @click="editor.setNodeProperty(row.node.id, 'collapsed', !row.node.collapsed)">
          <i :class="row.node.collapsed ? 'icon-folder' : 'icon-folder-open'"></i>
        </button>
        <i v-else-if="row.node.clip" class="icon-corner-down-right skin-editor-clip-mark" v-tooltip="t('pages.skineditor.layers.clip')"></i>
        <SkinEditorLayerThumb v-if="row.node.kind === 'layer'" :layer="row.node" :layout="editor.layout" :version="editor.version"/>

        <input v-if="renamingId === row.node.id" ref="renameInput" v-model="renameValue" class="zyn-input grow min-w-0 text-sm" @pointerdown.stop @keydown.enter="commitRename" @keydown.escape="renamingId = null" @blur="commitRename">
        <span v-else class="grow min-w-0 truncate text-sm" @dblclick="startRename(row.node)">{{ row.node.name }}</span>

        <button v-if="row.node.kind === 'layer'" class="skin-editor-target-badge" :class="[row.node.target, {'warning': legacyOverlay(row.node)}]" v-tooltip="t('pages.skineditor.layers.renderTarget') + ': ' + t('pages.skineditor.layers.target.' + row.node.target) + (legacyOverlay(row.node) ? ' · ' + t('pages.skineditor.layers.legacyOverlay') : '')" @pointerdown.stop @click="openTargetMenu($event, row.node)">
          {{ targetShort(row.node) }}
        </button>
        <button class="zyn-icon-btn small" :class="{'muted': !row.node.locked}" @pointerdown.stop v-tooltip="t('pages.skineditor.layers.lock')" @click="editor.setNodeProperty(row.node.id, 'locked', !row.node.locked)">
          <i :class="row.node.locked ? 'icon-lock' : 'icon-lock-open'"></i>
        </button>
      </div>
      <div v-if="!rows.length" class="p-3 text-sm opacity-60 text-center">{{ t('pages.skineditor.layers.empty') }}</div>
    </div>

  </section>
</template>
