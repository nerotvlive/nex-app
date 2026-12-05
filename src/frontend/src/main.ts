import { createApp } from 'vue';
import './assets/zyneon/css/shared.css';
import 'lucide-static/font/lucide.css';
import {
    i18n,
    createPrimaryRouter,
    createSecondaryRouter,
    connectRemoteWindow, createWebRouter, getApiStatus, installLogging, installPointerTracking, startGamepadNavigation, ZyneonSettings
} from './assets/zyneon/scripts'
import PrimaryFrame from './frames/PrimaryFrame.vue';
import SecondaryFrame from './frames/SecondaryFrame.vue';

const urlParams = new URLSearchParams(window.location.search)
const isSecondary = urlParams.get('mode') === 'secondary'
const isWeb = getApiStatus().version.build === "web-static";

await connectRemoteWindow();
installLogging();
installPointerTracking();
document.documentElement.dataset.os = getApiStatus().system.os.name.toLowerCase().split(' ')[0];

const app = createApp(isSecondary ? SecondaryFrame : PrimaryFrame)
app.use(i18n)
if(isWeb) {
    app.use(createWebRouter())
} else if(isSecondary) {
    app.use(createSecondaryRouter())
} else {
    app.use(createPrimaryRouter())
}
app.mount('#app');
startGamepadNavigation();
void ZyneonSettings.loadThemeFiles();

document.addEventListener('contextmenu', (e) => {
    e.preventDefault()
});

document.addEventListener('dragstart', function (e) {
    e.preventDefault();
});