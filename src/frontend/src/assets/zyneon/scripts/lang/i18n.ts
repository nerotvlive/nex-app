import { createI18n } from 'vue-i18n'
import de from '../../locales/de.json'
import en from '../../locales/en.json'
import fr from '../../locales/fr.json'

type MessageSchema = typeof en
const savedLocale = localStorage.getItem('user-lang') || navigator.language.split('-')[0]

/**
 * The vue-i18n instance with the English, German and French texts. Starts with the language the user chose (`user-lang`
 * in the local storage), otherwise English.
 */
export const i18n = createI18n<[MessageSchema], 'en' | 'de' | 'fr'>({
    legacy: false,
    locale: ['en', 'de', "fr"].includes(savedLocale) ? savedLocale : 'en',
    fallbackLocale: 'en',
    messages: {
        en,
        de: de as MessageSchema,
        fr: fr as MessageSchema
    }
})