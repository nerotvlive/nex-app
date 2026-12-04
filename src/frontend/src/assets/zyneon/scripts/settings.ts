import {WindowControls} from "./windowControls.ts";

/**
 * The view settings of the frontend (menu, frame, development mode, theme, ...), stored in the local storage. Use the
 * shared instance {@link ZyneonSettings}.
 */
export class settings {

    private classicMenu = false;
    private menuExpanded = false;
    private dev = false;
    private borderless = false;
    private secondaryFrame = false;
    private canReloadMain = false;

    private theme = "default";
    private roundingMultiplier = 1.00;
    private backgroundColor = "#131316"
    private backgroundAccent = "#8400ff"
    private backgroundAccentOpacity = 0.25;
    private language = "en";

    constructor() {
        if(localStorage.getItem("nexapp.neo.settings.theme."+this.theme+".classicMenu") === "true") {
            this.classicMenu = true;
        }

        const params = new URLSearchParams(window.location.search);
        if(params.has("borderless")) {
            this.setBorderless(params.get("borderless") === "true");
        } else {
            if(localStorage.getItem("nexapp.neo.settings.view.borderless") === "true") {
                this.borderless = true;
            }
        }

        const savedBgAccent = localStorage.getItem("nexapp.neo.settings.theme."+this.theme+".backgroundAccent");
        if (savedBgAccent !== null) {
            this.backgroundAccent = savedBgAccent || "#FF00FF";
        }
        const savedBgColor = localStorage.getItem("nexapp.neo.settings.theme."+this.theme+".backgroundColor");
        if (savedBgColor !== null) {
            this.backgroundColor = savedBgColor || "#202020";
        }
        const savedBgAccentOpacity = localStorage.getItem("nexapp.neo.settings.theme."+this.theme+".backgroundAccentOpacity");
        if (savedBgAccentOpacity !== null) {
            this.backgroundAccentOpacity = parseFloat(savedBgAccentOpacity) || 0.25;
        }
        const savedRoundingMultiplier = localStorage.getItem("nexapp.neo.settings.theme."+this.theme+".roundingMultiplier");
        if (savedRoundingMultiplier !== null) {
            if(savedRoundingMultiplier === "0") {
                document.documentElement.style.setProperty("--zyn-br", "0");
                this.roundingMultiplier = 0;
            } else {
                this.roundingMultiplier = parseFloat(savedRoundingMultiplier) || 1.00;
            }
        }
    }

    public get isSecondaryFrame(): boolean {
        return this.secondaryFrame;
    }

    public get useClassicMenu(): boolean {
        return this.classicMenu;
    }

    public get isMenuExpanded(): boolean {
        return this.menuExpanded;
    }

    public get isDev(): boolean {
        return this.dev;
    }

    public get isBorderless(): boolean {
        return this.borderless;
    }

    public getTheme(): string {
        return this.theme;
    }

    public getRoundingMultiplier(): number {
        return this.roundingMultiplier;
    }

    public getBackgroundColor(): string {
        return this.backgroundColor;
    }

    public getBackgroundAccent(): string {
        return this.backgroundAccent;
    }

    getBackgroundAccentOpacity(): number {
        return this.backgroundAccentOpacity;
    }

    public getLanguage(): string {
        return this.language;
    }

    public setClassicMenu(value: boolean) {
        this.classicMenu = value;
        localStorage.setItem("nexapp.neo.settings.theme."+this.theme+".classicMenu", value.toString());
        const body = document.body;
        if (body) {
            if (value) {
                body.classList.add("classic-menu");
            } else {
                body.classList.remove("classic-menu");
            }
        }
        this.reloadMain();
    }

    public setSecondaryFrame(value: boolean) {
        this.secondaryFrame = value;
    }

    public setDev(value: boolean) {
        this.dev = value;
    }

    private getOpacity(): string {
        let opacity = this.getBackgroundAccentOpacity();
        if (opacity < 0) opacity = 0;
        if (opacity > 1) opacity = 1;
        if (opacity >= 0.99) {
            return "99";
        }
        const percentValue = Math.round(opacity * 100);
        return percentValue.toString().padStart(2, '0');
    }

    public setRoundingMultiplier(changedViaRange:boolean,value: number) {
        this.roundingMultiplier = value;
        localStorage.setItem("nexapp.neo.settings.theme."+this.theme+".roundingMultiplier", value.toString());
        if (changedViaRange) {
            const numberInput = document.getElementById("background-rounded-number") as HTMLInputElement;
            if (numberInput) {
                numberInput.value = value.toString();
            }
        } else {
            const rangeInput = document.getElementById("background-rounded-range") as HTMLInputElement;
            if (rangeInput) {
                rangeInput.value = value.toString();
            }
        }
        document.documentElement.style.setProperty("--zyn-br", value+"rem");
        this.reloadMain();
    }

    public setBackgroundColor(value: string) {
        this.backgroundColor = value;
        localStorage.setItem("nexapp.neo.settings.theme."+this.theme+".backgroundColor", value);
        document.documentElement.style.setProperty("--zyn-background-color", value);
        this.reloadMain();
    }

    public setBackgroundAccent(value: string) {
        this.backgroundAccent = value;
        localStorage.setItem("nexapp.neo.settings.theme."+this.theme+".backgroundAccent", value);
        value = value + this.getOpacity();
        document.documentElement.style.setProperty("--zyn-background-body", "radial-gradient(circle at bottom right, "+value+" 0%, var(--zyn-background-color) 90%)");
        this.reloadMain();
    }

    public setBackgroundAccentOpacity(changedViaRange:boolean,value: number) {
        this.backgroundAccentOpacity = value;
        localStorage.setItem("nexapp.neo.settings.theme."+this.theme+".backgroundAccentOpacity", value.toString());
        if (changedViaRange) {
            const numberInput = document.getElementById("background-accOp-number") as HTMLInputElement;
            if (numberInput) {
                numberInput.value = value.toString();
            }
        } else {
            const rangeInput = document.getElementById("background-accOp-range") as HTMLInputElement;
            if (rangeInput) {
                rangeInput.value = value.toString();
            }
        }
        this.setBackgroundAccent(this.getBackgroundAccent());
    }

    public setMenuExpanded(value: boolean) {
        localStorage.setItem("nexapp.neo.settings.view.menu", value.toString());
        this.menuExpanded = value;
        const menu = document.getElementById("navigation");
        if(menu) {
            if(value) {
                menu.classList.add("active");
                if(window.hideNotifications) {
                    window.hideNotifications();
                }
                if(window.hideFriends) {
                    window.hideFriends();
                }
            } else {
                menu.classList.remove("active");
            }
        }
    }

    public toggleMenuExpanded() {
        this.setMenuExpanded(!this.isMenuExpanded);
    }

    public setBorderless(value: boolean) {
        this.borderless = value;
        localStorage.setItem("nexapp.neo.settings.view.borderless", value.toString());
        this.reloadMain();
    }

    public setCanReloadMain(value: boolean) {
        this.canReloadMain = value;
    }

    private reloadTimer: any = null;

    public reloadMain(force?: boolean) {
        if(force) {
            WindowControls.reloadMain();
            return;
        }
        if(this.canReloadMain) {
            if (this.reloadTimer) {
                clearTimeout(this.reloadTimer);
            }

            this.reloadTimer = setTimeout(() => {
                WindowControls.reloadAll();
                this.reloadTimer = null;
            }, 500);
        }
    }
}

/** The view settings of the frontend. */
export const ZyneonSettings = new settings();