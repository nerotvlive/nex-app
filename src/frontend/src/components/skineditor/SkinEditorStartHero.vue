<script setup lang="ts">
import {onBeforeUnmount, onMounted, ref} from "vue";
import {getLogger} from "../../assets/zyneon/scripts/logger.ts";
import {loadHeroSkin, loadSkinPreview, skinEditorSettings, type SkinSource, type SkinModel} from "../../assets/zyneon/scripts/skineditor";
import {SkinRenderer3D} from "../../assets/zyneon/scripts/skineditor/renderer3d.ts";

/** The skins shown when no skin was opened yet, one of them is picked by chance. */
const FALLBACK_SKINS: { source: string, model: SkinModel }[] = [
  {source: '/assets/zyneon/img/skins/Mark Mann (Classic).nexskin', model: 'classic'},
  {source: '/assets/zyneon/img/skins/Wilma Woman (Slim).nexskin', model: 'slim'}
];

const container = ref<HTMLDivElement | null>(null);
const ready = ref(false);
let renderer: SkinRenderer3D | null = null;

const pickSkin = (): { source: SkinSource, model: SkinModel } => {
  const hero = loadHeroSkin();
  if (hero) {
    return {source: hero.png, model: hero.model};
  }
  return FALLBACK_SKINS[Math.floor(Math.random() * FALLBACK_SKINS.length)]!;
};

onMounted(async () => {
  if (!container.value || !skinEditorSettings.enable3d || !SkinRenderer3D.isSupported()) {
    return;
  }
  try {
    renderer = new SkinRenderer3D(container.value, {powerPreference: skinEditorSettings.gpuPreference, antialias: skinEditorSettings.antialias, maxPixelRatio: skinEditorSettings.renderScale});
    const skin = pickSkin();
    const preview = await loadSkinPreview(skin.source, skin.model);
    if (!renderer) {
      return;
    }
    renderer.setShading(true);
    renderer.setLayout(preview.layout);
    renderer.updateTexture(preview.composite);
    renderer.setFixedView(0.5, 23, 51);
    renderer.setPose('wave');
    ready.value = true;
  } catch (error) {
    getLogger('SkinEditor').warn('Could not show the skin on the start page', error);
    renderer?.dispose();
    renderer = null;
  }
});

onBeforeUnmount(() => {
  renderer?.dispose();
  renderer = null;
});
</script>

<template>
  <div class="skin-editor-start-hero" :class="{'ready': ready}" aria-hidden="true">
    <div ref="container" class="absolute inset-0"></div>
  </div>
</template>
