import { defineConfig } from 'vite'
import tailwindcss from '@tailwindcss/vite'
import vue from '@vitejs/plugin-vue'
import type { Plugin } from 'vite'

/**
 * Adjusts the stylesheet of the Lucide icon font. It keeps only the woff2 file: the stylesheet also lists eot, woff,
 * ttf and svg (the svg alone is about 24 MB), which WebView2, WebKit and WebKitGTK never load but which would end up
 * in the build. It also drops the rule that puts the font on the whole `icon-*` element: `css/icons.css` puts it on
 * the `::before` only, like Bootstrap Icons did, so the element keeps the line metrics of the text around it.
 */
const lucideFont = (): Plugin => ({
    name: 'nex-lucide-font',
    enforce: 'pre',
    transform(code, id) {
        if (!id.split('?')[0].replace(/\\/g, '/').endsWith('lucide-static/font/lucide.css')) return null
        const fontFace = /@font-face\s*{[^}]*}/
        if (!fontFace.test(code)) throw new Error('lucide.css has no @font-face rule anymore')
        const iconRule = /\[class\^="icon-"\],\s*\[class\*=" icon-"\]\s*{[^}]*}/
        if (!iconRule.test(code)) throw new Error('lucide.css has no rule for [class^="icon-"] anymore')
        return code
            .replace(fontFace, `@font-face {\n  font-family: "lucide";\n  src: url('lucide.woff2') format('woff2');\n}`)
            .replace(iconRule, '')
    }
})

export default defineConfig({
    plugins: [
        lucideFont(),
        vue(),
        tailwindcss(),
    ],
    server: {
        port: 5278,
        strictPort: true
    },
    build: {
        outDir: 'dist',
        emptyOutDir: true
    },
    base: './',
})
