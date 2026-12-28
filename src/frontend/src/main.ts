import {showLanguage, startLanguage} from './assets/zyneon/scripts/lang/i18n';

// The texts of the language are loaded before the rest of the app, some modules translate texts when they load
await showLanguage(startLanguage);
await import('./app');
