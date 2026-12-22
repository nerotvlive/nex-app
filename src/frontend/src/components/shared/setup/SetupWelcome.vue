<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import {useLang, ZyneonSettings} from "../../../assets/zyneon/scripts";
import titleImage from "../../../assets/zyneon/img/nex-app-title.png";
import titleImageInvert from "../../../assets/zyneon/img/nex-app-title-invert.png";

const emit = defineEmits<{
  /** The user wants to start the setup. */
  (event: "next"): void
  /** The user skips the setup. */
  (event: "finish"): void
}>();

const {t} = useI18n();
const {setLang} = useLang();

/** The languages, `auto` follows the system. */
const LANGUAGES = ["auto", "en", "de", "fr"] as const;

/** The chosen language. */
const chosen = ref<string>(localStorage.getItem("user-lang") ?? "auto");

/** The logo for the light or dark background. */
const logo = computed(() => ZyneonSettings.appearance.light ? titleImageInvert : titleImage);

/**
 * @param code the language to use
 */
function choose(code: typeof LANGUAGES[number]) {
  chosen.value = code;
  setLang(code);
}
</script>

<template>
  <div class="welcome flex flex-col items-center text-center gap-6">
    <div class="welcome-logo-wrap relative"><span class="welcome-ring" aria-hidden="true"></span><img :src="logo" alt="NEX App" class="welcome-logo relative"></div>
    <div class="flex flex-col gap-2 welcome-rise" style="--delay: 0.35s">
      <h1 class="text-4xl font-bold">{{ t('pages.setup.welcome.title') }}</h1>
      <p class="opacity-70 max-w-xl text-lg">{{ t('pages.setup.welcome.description') }}</p>
    </div>
    <div class="flex flex-col items-center gap-2 welcome-rise" style="--delay: 0.55s">
      <span class="text-xs uppercase opacity-50"><i class="bi bi-translate mr-1"></i>{{ t('pages.setup.welcome.language') }}</span>
      <div class="flex flex-wrap justify-center gap-2" role="radiogroup" :aria-label="t('pages.setup.welcome.language')">
        <button v-for="code in LANGUAGES" :key="code" type="button" role="radio" class="zyn-btn compact welcome-language" :class="chosen === code ? 'accent' : 'darker'" :aria-checked="chosen === code" @click="choose(code)">{{ t('languages.' + code + '.name') }}</button>
      </div>
    </div>
    <div class="flex flex-col items-center gap-3 welcome-rise" style="--delay: 0.75s">
      <button type="button" class="zyn-btn accent welcome-start" @click="emit('next')">{{ t('pages.setup.welcome.start') }}<i class="bi bi-arrow-right"></i></button>
      <button type="button" class="zyn-btn compact transparent opacity-60 hover:opacity-100" @click="emit('finish')">{{ t('pages.setup.welcome.skip') }}</button>
    </div>
  </div>
</template>

<style scoped>
.welcome {
  padding-top: 3rem;
  padding-bottom: 3rem;
}

.welcome-logo {
  height: 3.5rem;
  width: auto;
  animation: welcome-logo 1.1s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.welcome-ring {
  position: absolute;
  inset: -2.5rem -3rem;
  border-radius: 50%;
  background: radial-gradient(closest-side, var(--zyn-accent-trans), transparent);
  animation: welcome-ring 3.5s ease-in-out infinite;
}

.welcome-rise {
  animation: welcome-rise 0.8s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: var(--delay, 0s);
}

.welcome-start {
  padding: 0.75rem 1.75rem;
  font-size: 1.05rem;
  gap: 0.6rem;
  box-shadow: 0 0.5rem 2rem color-mix(in srgb, var(--zyn-accent) 35%, transparent);
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}

.welcome-start:hover {
  transform: translateY(-2px);
  box-shadow: 0 0.75rem 2.5rem color-mix(in srgb, var(--zyn-accent) 50%, transparent);
}

.welcome-start i {
  transition: transform 0.2s ease;
}

.welcome-start:hover i {
  transform: translateX(3px);
}

@keyframes welcome-logo {
  from {
    opacity: 0;
    transform: scale(0.6);
    filter: blur(12px);
  }
  to {
    opacity: 1;
    transform: scale(1);
    filter: blur(0);
  }
}

@keyframes welcome-ring {
  0%, 100% {
    opacity: 0.5;
    transform: scale(0.9);
  }
  50% {
    opacity: 1;
    transform: scale(1.1);
  }
}

@keyframes welcome-rise {
  from {
    opacity: 0;
    transform: translateY(1.5rem);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}
</style>
