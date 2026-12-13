<script setup lang="ts">
import {onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {isApp, ZyneonSettings} from "../../assets/zyneon/scripts";
import ErrorGame from "./ErrorGame.vue";

const { t } = useI18n()
onMounted(() => {
  ZyneonSettings.setMenuExpanded(false);
  const error = document.querySelector('.error');
  if(error) {
    error.classList.add('active');
    const errorText = error.querySelector('.error h1');
    if (errorText) {
      if (errorText.querySelector('.gray-text')) {
        errorText.querySelector('.gray-text')?.classList.add('active');
      }
      if (errorText.querySelector('.special-text')) {
        errorText.querySelector('.special-text')?.classList.add('active');
      }
    }
  }
})

const urlParams = new URLSearchParams(window.location.search);
let errorCode = "500";
let errorMessage = t('pages.error.unknown');
let injectedError = "";

if(urlParams.get('errcode')) {
  errorCode = urlParams.get('errcode') || '500';
  injectedError = t('pages.error.injection');
}
if(urlParams.get('errmessage')) {
  errorMessage = urlParams.get('errmessage') || t('pages.error.unknown');
  injectedError = t('pages.error.injection');
}

const props = withDefaults(defineProps<{
  /** Shows a button back to the start page. */
  showHomeButton?: boolean
  /** Shows a button that reloads the page. */
  showRetryButton?: boolean
  /** The CSS background of the error code, usually a gradient. */
  accentColor?: string
  /** Lets a click on the icon start the small hidden game. */
  allowGame?: boolean
}>(), {
  showHomeButton: false,
  showRetryButton: false,
  accentColor: "-webkit-linear-gradient(#ffbaba, red)",
  allowGame: true
})

const redirect = (url: string) => {
  const urlParamsString = urlParams.toString();
  window.location.href = url + "?" + urlParamsString;
}

const view = ref("error");

const openGame = () => {
  if (props.allowGame && isApp) {
    view.value = 'game'
  }
}
</script>

<template>
  <div class="error relative h-full flex flex-col" v-if="view === 'error'">
    <div class="error-overlay"></div>
    <div class="error-content max-w-6xl mx-auto w-full py-4 grow flex flex-col justify-between items-center text-center">
      <div class="px-4">{{ injectedError }}</div>
      <div class="flex flex-col items-center">
        <div>
          <h1 ref="error-text" class="text-5xl sm:text-6xl md:text-7xl px-4 font-bold"><span class="gray-text"><slot name="error">{{ t('pages.error.title') }}</slot></span> <span class="special-text"><slot name="error-code">{{ errorCode }}</slot></span></h1>
          <p class="py-4 text-xl mx-24"><slot name="message">{{ errorMessage }}</slot></p>
        </div>
        <div class="flex gap-4 p-4 pt-8">
          <a @click="redirect('/')" class="zyn-btn" v-if="showHomeButton">
            <i class="bi bi-caret-left-fill mr-0.5"></i>
            {{ t('pages.error.buttons.home') }}
          </a>
          <a onclick="window.location.reload()" class="zyn-btn" v-if="showRetryButton">
            <i class="bi bi-arrow-clockwise mr-0.5"></i>
            {{ t('pages.error.buttons.retry') }}
          </a>
          <slot name="buttons">

          </slot>
        </div>
      </div>
      <div>
        <a @click="openGame" :class="{allowGame : 'cursor-crosshair'}">
          <i class="bi text-2xl" :class="allowGame ? 'bi-emoji-tear cursor-crosshair' : 'bi-emoji-grin'"></i>
        </a>
      </div>
    </div>
  </div>
  <ErrorGame v-else-if="view === 'game'" />
</template>

<style scoped>
.error {
  opacity: 0;
  background: var(--zyn-background-body);
  border-bottom: 1px solid #ffffff15;
  overflow: hidden;

  h1 {
    transform: translateY(2rem);
    animation: textIn 1s ease-in-out forwards;
  }

  .error-overlay {
    position: absolute;
    top: 0;
    left: 0;
    width: 100%;
    height: 100%;
    z-index: -1;
    background-image: linear-gradient(to right, #d1d5db20 1px, transparent 1px), linear-gradient(to bottom, #d1d5db20 1px, transparent 1px);
    background-size: 64px 64px;
    -webkit-mask-image: radial-gradient(ellipse 60% 60% at 50% 50%, #000 30%, transparent 70%);
    mask-image: radial-gradient(ellipse 60% 60% at 50% 50%, #000 30%, transparent 70%);
    animation: fadeIn 5s ease-in-out forwards;
  }

  .error-content {
    z-index: 2;
  }

  .gray-text, .special-text {
    background: -webkit-linear-gradient(#fff, #333);
    background-clip: text;
    -webkit-background-clip: text;
    -webkit-text-fill-color: transparent;

    opacity: 0;
  }

  .special-text {
    background: v-bind(accentColor);
    background-clip: text;
    -webkit-background-clip: text;
    -webkit-text-fill-color: transparent;
  }

  .gray-text.active {
    animation: fadeIn 2s ease-in-out forwards;
  }

  .special-text.active {
    animation: specialIn 3s ease-in-out forwards;
  }
}

.error.active {
  animation: fadeIn 1s ease-in-out forwards;
}
</style>