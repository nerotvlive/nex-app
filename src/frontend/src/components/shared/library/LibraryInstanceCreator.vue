<script setup lang="ts">
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {ref} from "vue";
const { t } = useI18n();

const props = withDefaults(
    defineProps<{
      modLoader?: string
      versionType?: string
    }>(),
    {
      modLoader: "vanilla",
      versionType: "stable"
    }
)

const modloader = ref(props.modLoader);
const versionType = ref(props.versionType);

const formatShortDate = (date: Date): string =>
    `${String(date.getFullYear())}.${date.getMonth() + 1}.${date.getDate()}`;
</script>

<template>
  <div class="settings flex flex-col gap-3">
    <Card>
      <div class="flex gap-2 p-4">
        <div class="w-24 h-24 shrink-0 zyn-ov-brighter-100 zyn-br">

        </div>
        <div class="w-full flex flex-col gap-2">
          <div class="flex gap-2">
            <input class="zyn-input w-full h-fit" type="text" :placeholder="t('pages.library.instance.creator.defaultName')">
            <input class="zyn-input w-full h-fit" type="text" :placeholder="formatShortDate(new Date())">
          </div>
          <div class="flex gap-2">
            <div class="zyn-segmented">
              <button :class="modloader === 'vanilla' ? 'active' : ''" @click="modloader = 'vanilla'">
                Vanilla
              </button>
              <button :class="modloader === 'fabric' ? 'active' : ''" @click="modloader = 'fabric'">
                Fabric
              </button>
              <button :class="modloader === 'forge' ? 'active' : ''" @click="modloader = 'forge'">
                Forge
              </button>
              <button :class="modloader === 'neoforge' ? 'active' : ''" @click="modloader = 'neoforge'">
                NeoForge
              </button>
              <button :class="modloader === 'quilt' ? 'active' : ''" @click="modloader = 'quilt'">
                Quilt
              </button>
            </div>
            <div class="zyn-segmented">
              <button :class="versionType === 'all' ? 'active' : ''" @click="versionType = 'all'">
                {{ t('pages.library.instance.creator.versions.all') }}
              </button>
              <button :class="versionType === 'stable' ? 'active' : ''" @click="versionType = 'stable'">
                {{ t('pages.library.instance.creator.versions.stable') }}
              </button>
              <button :class="versionType === 'experimental' ? 'active' : ''" @click="versionType = 'experimental'">
                {{ t('pages.library.instance.creator.versions.experimental') }}
              </button>
            </div>
          </div>
        </div>
      </div>
    </Card>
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
      <button class="zyn-btn accent compact">
        <i class="bi bi-plus-lg"/>
        <span>{{ t("pages.library.instance.creator.create") }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>

</style>