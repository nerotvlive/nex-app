<script setup lang="ts">
import {getApiStatus, ZyneonSettings} from "../assets/zyneon/scripts";
import {onMounted} from "vue";

const isApp = getApiStatus().version.build !== "web-static";

onMounted(() => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
});

</script>

<template>
  <div v-if="isApp">
    
  </div>
  <div v-else>
s
  </div>
</template>