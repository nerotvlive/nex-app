import { createI18n } from 'vue-i18n'
import en from '../../locales/en.json'

type MessageSchema = typeof en

/** The languages NEX App has texts for. */
export const APP_LANGUAGES = ['en', 'de', 'fr'] as const

/** A language NEX App has texts for. */
export type AppLanguage = typeof APP_LANGUAGES[number]

/**
 * @param code a language code, for example from `navigator.language`
 * @returns the code if NEX App has texts for it, otherwise English
 */
export const supportedLanguage = (code: string | null | undefined): AppLanguage =>
    (APP_LANGUAGES as readonly string[]).includes(code ?? '') ? code as AppLanguage : 'en'

const savedLocale = localStorage.getItem('user-lang') || navigator.language.split('-')[0]

/** The texts of the other languages, loaded when they are needed (English is always there as the fallback). */
const LOADERS: Record<string, () => Promise<unknown>> = import.meta.glob(['../../locales/*.json', '!../../locales/en.json'], {import: 'default'})

/**
 * The vue-i18n instance. Starts with the language the user chose (`user-lang` in the local storage), otherwise the one
 * of the system, otherwise English. Only English is in the main bundle, call {@link loadLanguage} before the app is
 * mounted and {@link showLanguage} to change it.
 */
export const i18n = createI18n<[MessageSchema], AppLanguage>({
    legacy: false,
    locale: 'en',
    fallbackLocale: 'en',
    messages: {
        en
    } as Record<AppLanguage, MessageSchema>
})

/** The languages whose texts are loaded. */
const loaded = new Set<AppLanguage>(['en'])

/**
 * Loads the texts of a language if they aren't loaded yet. A language that can't be loaded falls back to English.
 *
 * @param language the language
 * @returns `true` if its texts are there
 */
export async function loadLanguage(language: AppLanguage): Promise<boolean> {
    if (loaded.has(language)) return true
    const loader = LOADERS[`../../locales/${language}.json`]
    if (!loader) return false
    try {
        i18n.global.setLocaleMessage(language, await loader() as MessageSchema)
        loaded.add(language)
        return true
    } catch {
        return false
    }
}

/**
 * Shows a language, after its texts are loaded.
 *
 * @param language the language
 */
export async function showLanguage(language: AppLanguage): Promise<void> {
    const ready = await loadLanguage(language)
    const locale = i18n.global.locale as unknown as { value: string }
    locale.value = ready ? language : 'en'
}

/** The language the app starts with, see {@link i18n}. */
export const startLanguage: AppLanguage = supportedLanguage(savedLocale)
