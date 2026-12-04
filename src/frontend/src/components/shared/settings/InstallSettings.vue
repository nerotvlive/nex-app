<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import ErrorPage from "../../../pages/errors/ErrorPage.vue";
import {getApiStatus, showUpdateDialog} from "../../../assets/zyneon/scripts";
import { useUpdater } from "../../../assets/zyneon/scripts/types/updater.ts";

const { t } = useI18n();

type DetectedOs = "windows" | "macos" | "linux" | "unknown";
type DetectedArch = "amd64" | "arm64" | "unknown";

interface DownloadOption {
  key: string;
  label: string;
  url: string;
}

const KEY_LABELS: Record<string, string> = {
  "exe-amd64": "Windows Installer (.exe, x64)",
  "exe-arm64": "Windows Installer (.exe, ARM64)",
  "zip-amd64": "Windows ZIP (.zip, x64)",
  "zip-arm64": "Windows ZIP (.zip, ARM64)",
  "dmg-arm64": "macOS Installer (.dmg, ARM64)",
  "dmg-amd64": "macOS Installer (.dmg, x64)",
  "pkg-arm64": "macOS Package (.pkg, ARM64)",
  "pkg-amd64": "macOS Package (.pkg, x64)",
  "appimage-amd64": "Linux AppImage (x64)",
  "appimage-arm64": "Linux AppImage (ARM64)",
  "deb-amd64": "Debian / Ubuntu (.deb, x64)",
  "deb-arm64": "Debian / Ubuntu (.deb, ARM64)",
  "rpm-amd64": "Fedora / openSUSE (.rpm, x64)",
  "rpm-arm64": "Fedora / openSUSE (.rpm, ARM64)",
  "flatpak-amd64": "Flatpak (x64)",
  "flatpak-arm64": "Flatpak (ARM64)",
  "tar-amd64": "Linux Archive (.tar.gz, x64)",
  "tar-arm64": "Linux Archive (.tar.gz, ARM64)",
  jar: "Java Archive (.jar)",
};

function detectPlatform(): { os: DetectedOs; arch: DetectedArch } {
  let os: DetectedOs = "unknown";
  let arch: DetectedArch = "unknown";

  const ua = navigator.userAgent.toLowerCase();
  const platform = (
      (navigator as Navigator & { userAgentData?: { platform?: string } })
          .userAgentData?.platform ||
      navigator.platform ||
      ""
  ).toLowerCase();

  if (platform.includes("win") || ua.includes("windows")) {
    os = "windows";
  } else if (platform.includes("mac") || ua.includes("mac os") || ua.includes("darwin")) {
    os = "macos";
  } else if (platform.includes("linux") || ua.includes("x11")) {
    os = "linux";
  }

  const uaDataArch = (
      navigator as Navigator & { userAgentData?: { architecture?: string } }
  ).userAgentData?.architecture?.toLowerCase();

  if (uaDataArch) {
    if (uaDataArch.includes("arm")) arch = "arm64";
    else if (uaDataArch.includes("x86") || uaDataArch.includes("64")) arch = "amd64";
  } else if (ua.includes("aarch64") || ua.includes("arm64")) {
    arch = "arm64";
  } else if (
      ua.includes("x86_64") ||
      ua.includes("x64") ||
      ua.includes("win64") ||
      ua.includes("wow64")
  ) {
    arch = "amd64";
  }

  return { os, arch };
}

const isApp = getApiStatus().version.build !== "web-static";
const { latestVersion, loading, error, fetchUpdater } = useUpdater("stable");
const detectedPlatform = ref(detectPlatform());

onMounted(async () => {
  detectedPlatform.value = detectPlatform();
  await fetchUpdater();
});

const hasValidRelease = computed(() => !error.value && !!latestVersion.value);

const allDownloads = computed<DownloadOption[]>(() => {
  const release = latestVersion.value;
  if (!release) return [];

  const list: DownloadOption[] = [];
  for (const [key, label] of Object.entries(KEY_LABELS)) {
    const url = release[key];
    if (typeof url === "string" && url.length > 0) {
      list.push({ key, label, url });
    }
  }
  return list;
});

const primaryDownload = computed<DownloadOption | null>(() => {
  const release = latestVersion.value;
  if (!release) return null;

  const { os, arch } = detectedPlatform.value;
  if (os === "unknown") return null;

  const candidates: string[] = [];
  if (os === "windows") {
    if (arch === "arm64") candidates.push("exe-arm64", "zip-arm64");
    else if (arch === "amd64") candidates.push("exe-amd64", "zip-amd64");
    else candidates.push("exe-amd64", "exe-arm64", "zip-amd64", "zip-arm64");
  } else if (os === "macos") {
    if (arch === "arm64") candidates.push("dmg-arm64", "pkg-arm64");
    else if (arch === "amd64") candidates.push("dmg-amd64", "pkg-amd64");
    else candidates.push("dmg-arm64", "dmg-amd64", "pkg-arm64", "pkg-amd64");
  } else if (os === "linux") {
    if (arch === "arm64") candidates.push("appimage-arm64", "deb-arm64", "tar-arm64");
    else if (arch === "amd64") candidates.push("appimage-amd64", "deb-amd64", "tar-amd64");
    else candidates.push("appimage-amd64", "appimage-arm64", "deb-amd64", "tar-amd64");
  }

  for (const key of candidates) {
    const url = release[key];
    if (typeof url === "string" && url.length > 0) {
      return {
        key,
        label: KEY_LABELS[key] ?? key,
        url,
      };
    }
  }

  return null;
});

const otherDownloads = computed<DownloadOption[]>(() => {
  if (!primaryDownload.value) return allDownloads.value;
  return allDownloads.value.filter((item) => item.key !== primaryDownload.value?.key);
});
</script>

<template>
  <ErrorPage v-if="!isApp" accent-color="-webkit-linear-gradient(#ffbaba, var(--zyn-accent))" :allow-game="false">
    <template #error>{{ t("pages.download.title") }}</template>
    <template #error-code>NEX App</template>
    <template #message>{{ t("pages.download.text") }}</template>
    <template #buttons>
      <div class="flex flex-col items-center gap-3">
        <template v-if="error || (!loading && !hasValidRelease)">
          <a href="https://github.com/nerotvlive/nex-app/releases/latest" target="_blank" class="zyn-btn accent">
            <i class="bi bi-download mr-0.5"></i>
            {{ t("pages.download.button") }}
          </a>
        </template>

        <template v-else-if="hasValidRelease">
          <a v-if="primaryDownload" :href="primaryDownload.url" target="_blank" class="zyn-btn accent">
            <i class="bi bi-download mr-0.5"></i>
            {{ t("pages.download.button") }} ({{ primaryDownload.label }})
          </a>

          <div v-if="!primaryDownload && allDownloads.length > 0" class="flex flex-wrap justify-center gap-2">
            <a v-for="item in allDownloads" :key="item.key" :href="item.url" target="_blank" class="zyn-btn">
              <i class="bi bi-download mr-0.5"></i>
              {{ item.label }}
            </a>
          </div>

          <details v-if="primaryDownload && otherDownloads.length > 0" class="mt-1 text-left">
            <summary class="cursor-pointer text-sm opacity-80">
              {{ t("pages.download.more") }}
            </summary>
            <div class="mt-2 flex flex-wrap justify-center gap-2">
              <a v-for="item in otherDownloads" :key="item.key" :href="item.url" target="_blank" class="zyn-btn">
                <i class="bi bi-download mr-0.5"></i>
                {{ item.label }}
              </a>
            </div>
          </details>
        </template>
      </div>
    </template>
  </ErrorPage>


  <ErrorPage v-if="isApp && getApiStatus().version.update" accent-color="-webkit-linear-gradient(#ffbaba, var(--zyn-accent))" :allow-game="false">
    <template #error><p></p></template>
    <template #error-code>{{ t('overlay.updater.title') }}</template>
    <template #message>{{ t('overlay.updater.text') }}</template>
    <template #buttons>
      <a class="zyn-btn accent" @click="showUpdateDialog(true)">{{ t('overlay.updater.update') }}</a>
    </template>
  </ErrorPage>
</template>