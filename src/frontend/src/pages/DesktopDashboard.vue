<script setup lang="ts">
import {ZyneonSettings} from "../assets/zyneon/scripts";
import {onMounted} from "vue";

onMounted(() => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
});

</script>

<template>

</template>