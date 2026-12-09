<script setup lang="ts">
import {isApp, ZyneonSettings} from "../assets/zyneon/scripts";
import {onMounted} from "vue";
import DesktopDashboard from "../components/shared/dashboard/DesktopDashboard.vue";
import WebDashboard from "../components/shared/dashboard/WebDashboard.vue";

onMounted(() => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
});
</script>

<template>
    <div class="w-full h-full">
      <DesktopDashboard v-if="isApp"/>
      <WebDashboard v-else/>
    </div>
</template>