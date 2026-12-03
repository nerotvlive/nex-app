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
  <div v-else class="w-full h-full flex flex-col justify-center items-center">
    <h1 class="text-2xl font-bold">The NEX App website/web version is still work in progress.</h1>
    <router-link to="/skineditor" class="opacity-50">But you can use the Skin Editor!</router-link>
  </div>
</template>