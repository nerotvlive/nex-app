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

const DISMISSED_STORAGE_KEY = "zyn:dismissed-notifications";

const { t } = useI18n();
const notifications = ref<NotificationData>(getNotifications());
const dismissedIds = ref<Set<string>>(loadDismissedIds());

interface NotificationCategory {
  key: keyof Pick<NotificationData, "errors" | "warnings" | "announcements" | "news">;
  label: string;
  items: NotificationItem[];
}

function loadDismissedIds(): Set<string> {
  try {
    const raw = localStorage.getItem(DISMISSED_STORAGE_KEY);
    if (!raw) return new Set();
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? new Set(parsed.map(String)) : new Set();
  } catch {
    return new Set();
  }
}

function saveDismissedIds(ids: Set<string>): void {
  try {
    localStorage.setItem(DISMISSED_STORAGE_KEY, JSON.stringify([...ids]));
  } catch {
    // Ignore storage quota or access errors
  }
}

function isDismissed(id: string): boolean {
  return dismissedIds.value.has(id);
}

function dismissNotification(item: NotificationItem): void {
  if (!item.dismissable || !item.id) return;
  const next = new Set(dismissedIds.value);
  next.add(item.id);
  dismissedIds.value = next;
  saveDismissedIds(next);
}

function normalizeItems(items: NotificationItem[] = []): NotificationItem[] {
  const deduped: NotificationItem[] = [];

  for (const item of items) {
    if (item.id) {
      const existingIndex = deduped.findIndex((existing) => existing.id === item.id);
      if (existingIndex !== -1) {
        deduped.splice(existingIndex, 1);
      }
    }
    deduped.push(item);
  }

  return deduped.filter((item) => !(item.dismissable && item.id && isDismissed(item.id)));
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
  { key: "errors", label: "Errors", items: normalizeItems(notifications.value.errors) },
  { key: "warnings", label: "Warnings", items: normalizeItems(notifications.value.warnings) },
  { key: "announcements", label: "Announcements", items: normalizeItems(notifications.value.announcements) },
  { key: "news", label: "News", items: normalizeItems(notifications.value.news) },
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
            <CardStructured :background-override="styleCard(category.key)" v-for="(item, index) in category.items" :key="item.id || `${category.key}-${index}-${item.header}`" class="text-sm">
              <template #header>
                <div class="flex items-center justify-between gap-2">
                  <strong>{{ item.header }}</strong>
                  <button v-if="item.dismissable" type="button" class="text-xs opacity-70 hover:opacity-100" @click="dismissNotification(item)">
                    ✕
                  </button>
                </div>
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