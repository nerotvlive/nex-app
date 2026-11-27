<script setup lang="ts">
import CardStructured from "./CardStructured.vue";
import { useI18n } from "vue-i18n";
import {
  getNotifications,
  type NotificationData,
  type NotificationItem,
  useLang
} from "../../../assets/zyneon/scripts";
import { computed, ref } from "vue";

const { t } = useI18n();
const notifications = ref<NotificationData>(getNotifications());

interface NotificationCategory {
  key: keyof Pick<NotificationData, "errors" | "warnings" | "announcements" | "news">;
  label: string;
  items: NotificationItem[];
}

function formatTimestamp(timestamp: string | number): string {
  if (timestamp === "now") {
    return "now";
  }

  const millis = typeof timestamp === "number" ? timestamp : Number(timestamp);
  if (Number.isNaN(millis)) {
    return String(timestamp);
  }

  return new Intl.DateTimeFormat(useLang().locale.value, {
    dateStyle: "medium",
    timeStyle: "short",
  }).format(new Date(millis));
}

function styleCard(key: NotificationCategory["key"] | string): string {
  switch (key) {
    case "errors":
      return "var(--zyn-danger-trans)";
    case "warnings":
      return "var(--zyn-warning-trans)";
    case "announcements":
      return "var(--zyn-accent-trans)";
    default:
      return "var(--zyn-ov-brighter)";
  }
}

const categories = computed<NotificationCategory[]>(() => [
  { key: "errors", label: "Errors", items: notifications.value.errors ?? [] },
  { key: "warnings", label: "Warnings", items: notifications.value.warnings ?? [] },
  { key: "announcements", label: "Announcements", items: notifications.value.announcements ?? [] },
  { key: "news", label: "News", items: notifications.value.news ?? [] },
]);

const hasAnyNotifications = computed(() =>
    categories.value.some((category) => category.items.length > 0)
);
</script>

<template>
  <CardStructured class="mr-2 mb-2 grow notifications-card z-10 overflow-hidden overflow-y-auto scrollbar-none" backgroundOverride="var(--zyn-background)">
    <template #header>
      <strong>{{ t('menu.notifications') }}</strong>
    </template>
    <template #content>
      <div v-if="hasAnyNotifications" class="flex flex-col gap-4">
        <template v-for="category in categories" :key="category.key">
          <section v-if="category.items.length > 0" class="flex flex-col gap-2">
            <h3 class="text-sm font-semibold uppercase tracking-wide">
              {{ category.label }}
            </h3>
            <CardStructured :background-override="styleCard(category.key)" v-for="(item, index) in category.items" :key="`${category.key}-${index}-${item.header}`" class="text-sm">
              <template #header>
                <strong>{{ item.header }}</strong>
              </template>
              <template #content>
                {{ item.text }}
              </template>
              <template #footer class="text-xs opacity-75">
                <p>
                  <span v-if="item.footer">{{ item.footer }}<br></span>
                  <span class="opacity-50">{{ formatTimestamp(item.timestamp) }}</span>
                </p>
              </template>
            </CardStructured>
          </section>
        </template>
      </div>
    </template>
  </CardStructured>
</template>