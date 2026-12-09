<script setup lang="ts">

import Card from "./Card.vue";
</script>

<template>
  <div class="w-full relative">
    <Card class="absolute w-full p-2 px-3">
      <div class="flex justify-between items-center">
        <div>
          <slot name="start"></slot>
        </div>
        <div class="grow">
          <slot name="end"></slot>
        </div>
      </div>
    </Card>
  </div>
</template>

<style scoped>

</style>