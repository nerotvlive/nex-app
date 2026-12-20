<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useInstanceImages, type LocalInstance} from "../../../assets/zyneon/scripts/instances";
import {diceClass, rollDice} from "../../../assets/zyneon/scripts/instanceDice";

const props = defineProps<{
  /** The instance to show the picture of. */
  instance: LocalInstance
}>();

const images = useInstanceImages(() => props.instance, ["icon", "thumbnail"]);

/** `true` once the pictures were looked up, so the die doesn't flash up before a picture is there. */
const settled = ref(false);
watch(images, () => settled.value = true);

/** @returns the icon, the thumbnail if there is no icon, `null` if there is neither */
const picture = computed(() => images.value.icon ?? images.value.thumbnail);

/** The die that stands in for a missing picture: rolled once when the icon appears, so it doesn't change while it is shown. */
const dice = diceClass(rollDice());
</script>

<template>
  <img v-if="picture" :src="picture" class="instance-icon zyn-br-xs" alt="" draggable="false">
  <i v-else-if="settled" class="bi instance-icon instance-icon-dice" :class="dice"/>
  <span v-else class="instance-icon"></span>
</template>

<style scoped>
.instance-icon {
  flex: 0 0 auto;
  width: 1.5rem;
  height: 1.5rem;
  object-fit: cover;
}

.instance-icon-dice {
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 1.4rem;
}
</style>
