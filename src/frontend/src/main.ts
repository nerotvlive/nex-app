import { createApp } from 'vue';
import './assets/zyneon/css/shared.css';
import 'lucide-static/font/lucide.css';
import {
    i18n,
    createPrimaryRouter,
    createSecondaryRouter,
    createWebRouter, getApiStatus, installContextMenu, installLogging, installTooltips, vTooltip, installPointerTracking, startGamepadNavigation, ZyneonSettings
} from './assets/zyneon/scripts'
import PrimaryFrame from './frames/PrimaryFrame.vue';
import SecondaryFrame from './frames/SecondaryFrame.vue';

const urlParams = new URLSearchParams(window.location.search)
const isSecondary = urlParams.get('mode') === 'secondary'
const isApp:boolean = (navigator as any).userAgent.includes("Zyneon-NEXApp");

installLogging();
installPointerTracking();
document.documentElement.dataset.os = getApiStatus().system.os.name.toLowerCase().split(' ')[0];

const app = createApp(isSecondary ? SecondaryFrame : PrimaryFrame)
app.use(i18n)
app.directive('tooltip', vTooltip)
if(!isApp) {
    app.use(createWebRouter())
} else if(isSecondary) {
    app.use(createSecondaryRouter())
} else {
    app.use(createPrimaryRouter())
}
app.mount('#app');
startGamepadNavigation();
void ZyneonSettings.loadThemeFiles();

declare global {
    interface Window {
        /** Opens the Web Inspector of the window, only bound in development mode (`-d`). */
        openDevTools?: () => Promise<unknown>;
    }
}

// F12 opens the Web Inspector in development mode, the binding only exists there
document.addEventListener('keydown', (e) => {
    if (e.key === 'F12' && typeof window.openDevTools === 'function') {
        e.preventDefault();
        void window.openDevTools();
    }
});

installContextMenu();
installTooltips();

document.addEventListener('dragstart', function (e) {
    e.preventDefault();
});