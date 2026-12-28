import { useI18n } from 'vue-i18n'
import {ZyneonSettings} from "../settings.ts";
import {showLanguage, supportedLanguage} from "./i18n.ts";

/**
 * Gives the current language and `setLang` to change it: a language code saves it, `auto` follows the browser and
 * `reset` forgets the choice and reloads the page. Every change reloads the main window as well.
 */
export const useLang = () => {
    const { locale } = useI18n()

    const setLang = (lang: 'de' | 'en' | 'fr' | 'auto' | 'reset') => {
        if(lang === 'auto') {
            localStorage.removeItem('user-lang')
            void showLanguage(supportedLanguage(navigator.language.split('-')[0]))
        } else if (lang === 'de' || lang === 'en' || lang === 'fr') {
            localStorage.setItem('user-lang', lang)
            void showLanguage(lang)
        } else if(lang === 'reset') {
            localStorage.removeItem('user-lang')
            window.location.reload()
        }
        ZyneonSettings.reloadMain()
    }

    return {
        locale,
        setLang
    }
}