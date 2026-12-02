<script setup lang="ts">
import {onMounted} from "vue";
import {ZyneonSettings} from "../assets/zyneon/scripts";

onMounted(() => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
});
</script>

<template>

</template>

<style>

</style>