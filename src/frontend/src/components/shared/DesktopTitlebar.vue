<script setup lang="ts">
  import '../../assets/zyneon/css/components/desktop-titlebar.css';
  import DesktopTitlebarButtons from "./DesktopTitlebarButtons.vue";
  import {onMounted, ref} from "vue";
  import {WindowControls, ZyneonSettings, vContextMenu, type ContextMenuEntry} from "../../assets/zyneon/scripts";

  withDefaults(
      defineProps<{
        /** The text shown in the title bar. */
        title?: string
        /** Passed on to `DesktopTitlebarButtons`. */
        hideInsteadClose?: boolean
      }>(),
      {
        title: "NEX App",
        hideInsteadClose: false
      }
  )

  const canPlace = ref(false);

  onMounted(async () => {
    canPlace.value = await WindowControls.canPlace();
  });

  /** The entries of the title bar, debug entries of the window only exist in development mode. */
  const titlebarMenu = (): ContextMenuEntry[] => {
    return [
      {
        id: "windowOptions", labelKey: "contextMenu.windowOptions.title", icon: "bi bi-window",
        children: [
          {
            id: "center", labelKey: "contextMenu.windowOptions.center", icon: "bi bi-crosshair", visible: canPlace.value, action: () => WindowControls.center()
          },
          {
            id: "resetSize", labelKey: "contextMenu.windowOptions.resetSize", icon: "bi bi-arrows-angle-contract", action: () => WindowControls.resetSize()
          }
        ]
      }
    ];
  };
</script>

<template>
  <div class="titlebar min-h-10 max-h-10 w-full flex" v-context-menu="titlebarMenu" data-tauri-drag-region>
    <div class="content min-h-10 max-h-10 w-full">
      <div class="start">
        <slot name="start"></slot>
      </div>
      <div class="title w-full absolute flex items-center justify-center pointer-events-none">
        <slot name="title">
          <span :class="ZyneonSettings.isBorderless ? '' : 'hidden'">{{ title }}</span>
        </slot>
      </div>
      <div class="end grow">
        <slot name="end"></slot>
        <DesktopTitlebarButtons :hideInsteadClose="hideInsteadClose">
      <template #additional-buttons>
        <slot name="additional-buttons"></slot>
      </template>
        </DesktopTitlebarButtons>
      </div>
    </div>
  </div>
</template>