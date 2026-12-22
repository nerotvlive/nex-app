<script setup lang="ts">
import CardStructured from "./CardStructured.vue";
import { useI18n } from "vue-i18n";
import {
  dismissNotification, isApp,
  hasFreshNotifications,
  type NotificationCategoryKey,
  type NotificationItem, showUpdateDialog,
  useLang,
  useNotificationData,
  visibleNotifications
} from "../../../assets/zyneon/scripts";
import { computed } from "vue";
import Badge from "./Badge.vue";
import Collapsable from "./Collapsable.vue";

const { t } = useI18n();

/** The parts of the text of a message about the own mods after a pack update, in their order. */
const OWN_MOD_PARTS = ["updated", "disabled", "unknown"] as const;

/**
 * @param item a notification
 * @returns its heading, from the texts of the app for its messages
 */
function headerOf(item: NotificationItem): string {
  return item.i18n ? t(`notifications.${item.i18n}.header`, item.params ?? {}) : item.header;
}

/**
 * @param item a notification
 * @returns its text; a message about own mods lists only the parts that have mods
 */
function textOf(item: NotificationItem): string {
  if (!item.i18n) return item.text;
  const params = item.params ?? {};
  if (item.i18n === "ownMods") {
    return OWN_MOD_PARTS.filter(part => params[part]).map(part => t(`notifications.ownMods.${part}`, {...params, list: params[part]})).join("\n");
  }
  return t(`notifications.${item.i18n}.text`, params);
}
const notifications = useNotificationData();

interface NotificationCategory {
  key: NotificationCategoryKey;
  items: NotificationItem[];
}

function formatTimestamp(timestamp: string | number): string {
  if (timestamp === "now") {
    return Date.now().toString();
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
      return "var(--zyn-bg-danger-trans)";
    case "warnings":
      return "var(--zyn-bg-warning-trans)";
    case "announcements":
      return "var(--zyn-bg-accent-trans)";
    default:
      return "var(--zyn-ov-brighter-100)";
  }
}

function styleText(key: NotificationCategory["key"] | string): string {
  switch (key) {
    case "errors":
      return "zyn-text-danger";
    case "warnings":
      return "zyn-text-warning";
    case "announcements":
      return "zyn-text-accent-alt";
    default:
      return "zyn-foreground-alt";
  }
}

const categories = computed<NotificationCategory[]>(() => [
  { key: "errors", items: visibleNotifications(notifications.value.errors) },
  { key: "warnings", items: visibleNotifications(notifications.value.warnings) },
  { key: "announcements", items: visibleNotifications(notifications.value.announcements) },
  { key: "news", items: visibleNotifications(notifications.value.news) }
]);

const hasAnyNotifications = computed(() =>
    categories.value.some((category) => category.items.length > 0)
);
</script>

<template>
  <CardStructured class="mr-2 mb-2 grow notifications-card z-10 overflow-hidden overflow-y-auto scrollbar-none" background-override="var(--zyn-background)" borderOverride="1px solid var(--zyn-ov-brighter-200)" padding-x="0" padding-y="0">
    <template #header>
      <div class="flex justify-between items-center px-3 pt-2 pb-1.75">
        <strong>{{ t('menu.notifications') }}</strong>
      </div>
    </template>
    <template #content>
      <div v-if="hasAnyNotifications" class="flex flex-col gap-2 py-2">
        <template v-for="category in categories" :key="category.key">
          <Collapsable v-if="category.items.length > 0" :active="category.key === 'announcements' || category.key === 'news' || !isApp">
            <template #header>
              <span class="zyn-foreground flex gap-1 items-center">
                {{ t("panels.notifications."+category.key) }}
                <Badge background="var(--zyn-ov-brighter-200)" :class="hasFreshNotifications(category.items) ? styleText(category.key) : 'opacity-50'">
                  {{ category.items.length }}
                </Badge>
              </span>
            </template>
            <template #content>
              <CardStructured v-for="(item, index) in category.items" :key="item.id || `${category.key}-${index}-${item.header}`" class="my-2 mx-2 overflow-hidden zyn-br" :background-override="styleCard(category.key)">
                <template #header>
                  <div class="flex items-center justify-between w-full text-sm">
                    <strong class="zyn-foreground-alt font-semibold mb-1">
                      {{ headerOf(item) }}
                      <span v-if="item.count && item.count > 1" class="zyn-badge ml-1">×{{ item.count }}</span>
                    </strong>
                    <button v-if="item.dismissable" type="button" class="text-xs transition opacity-50 cursor-pointer hover:opacity-100 zyn-foreground-alt" @click="dismissNotification(item)">
                      ✕
                    </button>
                  </div>
                </template>
                <template #content>
                  <span class="text-sm whitespace-pre-line">{{ textOf(item) }}</span>
                </template>
                <template #footer>
                  <span class="text-sm flex flex-col">
                    <span v-if="item.footer" class="break-words">{{ item.footer }}</span>
                    <span v-if="item.type !== 'nexapp-update'" class="opacity-50">{{ formatTimestamp(item.timestamp) }}</span>
                    <button v-if="item.type === 'nexapp-update'" @click="showUpdateDialog(true)" class="zyn-btn accent compact">{{ t("overlay.updater.update") }}</button>
                  </span>
                </template>
              </CardStructured>
            </template>
          </Collapsable>
        </template>
      </div>
    </template>
  </CardStructured>
</template>
