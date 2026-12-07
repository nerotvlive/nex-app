<script setup lang="ts">

import Card from "../desktopelements/Card.vue";
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <div>
      <strong>Zuletzt gespielt</strong>
      <div class="flex gap-2 mt-2">
        <Card class="p-3">
          <div class="flex gap-3">
            <div class="h-12 w-12 zyn-bg-accent zyn-br-sm text-xs flex justify-center items-center text-center">
              icon/<br>
              image
            </div>
            <div class="flex flex-col">
              <strong>Instance name</strong>
              <span class="opacity-50 text-sm">Info, last played, playtime</span>
            </div>
            <div class="flex justify-center items-center">
              <button class="zyn-btn compact">
                <i class="bi bi-play-fill"></i>
              </button>
            </div>
          </div>
        </Card>
        <Card class="p-3">
          <div class="flex gap-3">
            <div class="h-12 w-12 zyn-bg-accent zyn-br-sm text-xs flex justify-center items-center text-center">
              icon/<br>
              image
            </div>
            <div class="flex flex-col">
              <strong>Instance name</strong>
              <span class="opacity-50 text-sm">Info, last played, playtime</span>
            </div>
            <div class="flex justify-center items-center">
              <button class="zyn-btn compact">
                <i class="bi bi-play-fill"></i>
              </button>
            </div>
          </div>
        </Card>
        <Card class="p-3">
          <div class="flex gap-3">
            <div class="h-12 w-12 zyn-bg-accent zyn-br-sm text-xs flex justify-center items-center text-center">
              icon/<br>
              image
            </div>
            <div class="flex flex-col">
              <strong>Instance name</strong>
              <span class="opacity-50 text-sm">Info, last played, playtime</span>
            </div>
            <div class="flex justify-center items-center">
              <button class="zyn-btn compact">
                <i class="bi bi-play-fill"></i>
              </button>
            </div>
          </div>
        </Card>
      </div>
    </div>
  </div>
</template>

<style scoped>

</style>