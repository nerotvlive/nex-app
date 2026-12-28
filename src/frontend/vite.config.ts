import { defineConfig } from 'vite'
import tailwindcss from '@tailwindcss/vite'
import vue from '@vitejs/plugin-vue'
import type { Plugin } from 'vite'
import { mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { dirname, join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

/**
 * `subset-font` (HarfBuzz as WebAssembly) ships without types, it is loaded as CommonJS with the one signature used
 * here: keeps only the glyphs of the given characters in a font.
 */
const subsetFont: (font: Buffer, text: string, options: { targetFormat: 'woff2', dropTables?: string[] }) => Promise<Buffer> =
    createRequire(import.meta.url)('subset-font')

/** The sources that are searched for the Lucide icons the app uses. */
const SOURCES = fileURLToPath(new URL('./src', import.meta.url))

/** Where the reduced font is written during a build, vite then takes it into the build like any other file. */
const SUBSET_FONT = fileURLToPath(new URL('./node_modules/.cache/nex-lucide/lucide.woff2', import.meta.url))

/**
 * Finds the Lucide icons the app uses: every `icon-<name>` in the files under `src`. A name that is only completed at
 * runtime (`icon-dice-${eyes}`) keeps every icon that starts with the written part. Names built with `+` can't be
 * found, so they stop the build.
 *
 * @param icons the names of all Lucide icons, without `icon-`
 * @returns the names the app uses
 */
const usedIcons = (icons: string[]): Set<string> => {
    const used = new Set<string>()
    const files = readdirSync(SOURCES, {recursive: true, encoding: 'utf8'}).filter(file => /\.(vue|ts|css|html|json)$/.test(file))
    for (const file of files) {
        const code = readFileSync(join(SOURCES, file), 'utf8')
        if (/['"`]icon-['"`]\s*\+/.test(code)) throw new Error(`${file} builds an icon name with +, write the whole name (or a template like \`icon-dice-\${eyes}\`) so the build finds it`)
        for (const match of code.matchAll(/icon-([a-z0-9]+(?:-[a-z0-9]+)*)(-?)(\$\{)?/g)) {
            if (match[3]) {
                const prefix = match[1] + match[2]
                const matching = icons.filter(icon => icon.startsWith(prefix))
                if (matching.length === 0) throw new Error(`${file} names icons starting with icon-${prefix}, Lucide has none`)
                matching.forEach(icon => used.add(icon))
            } else if (icons.includes(match[1])) {
                used.add(match[1])
            }
        }
    }
    return used
}

/**
 * Adjusts the stylesheet of the Lucide icon font. It keeps only the woff2 file: the stylesheet also lists eot, woff,
 * ttf and svg (the svg alone is about 24 MB), which WebView2, WebKit and WebKitGTK never load but which would end up
 * in the build. It also drops the rule that puts the font on the whole `icon-*` element: `css/icons.css` puts it on
 * the `::before` only, like Bootstrap Icons did, so the element keeps the line metrics of the text around it.
 * <p>
 * In a build it also keeps only the icons the app uses (see {@link usedIcons}): their rules in the stylesheet and
 * their glyphs in the font, about 180 of more than 2,500. The dev server keeps all of them. The ligature table (GSUB)
 * is dropped, HarfBuzz can't subset the one of Lucide and the app never types icon names as text.
 */
const lucideFont = (): Plugin => {
    let build = false
    return {
        name: 'nex-lucide-font',
        enforce: 'pre',
        configResolved(config) {
            build = config.command === 'build'
        },
        async transform(code, id) {
            const file = id.split('?')[0]
            if (!file.replace(/\\/g, '/').endsWith('lucide-static/font/lucide.css')) return null
            const fontFace = /@font-face\s*{[^}]*}/
            if (!fontFace.test(code)) throw new Error('lucide.css has no @font-face rule anymore')
            const iconRule = /\[class\^="icon-"\],\s*\[class\*=" icon-"\]\s*{[^}]*}/
            if (!iconRule.test(code)) throw new Error('lucide.css has no rule for [class^="icon-"] anymore')
            let font = 'lucide.woff2'
            let css = code.replace(iconRule, '')
            if (build) {
                const rule = /\.icon-([a-z0-9-]+)::before\s*{\s*content:\s*"\\([0-9a-f]+)";\s*}\s*/g
                const glyphs = new Map([...css.matchAll(rule)].map(match => [match[1], match[2]]))
                if (glyphs.size < 1000) throw new Error(`lucide.css has only ${glyphs.size} icon rules, its format changed`)
                const used = usedIcons([...glyphs.keys()])
                css = css.replace(rule, (whole, name: string) => used.has(name) ? whole : '')
                const text = [...used].map(name => String.fromCodePoint(parseInt(glyphs.get(name)!, 16))).join('')
                mkdirSync(dirname(SUBSET_FONT), {recursive: true})
                writeFileSync(SUBSET_FONT, await subsetFont(readFileSync(join(dirname(file), 'lucide.woff2')), text, {targetFormat: 'woff2', dropTables: ['GSUB']}))
                font = relative(dirname(file), SUBSET_FONT).replace(/\\/g, '/')
            }
            return css.replace(fontFace, `@font-face {\n  font-family: "lucide";\n  src: url('${font}') format('woff2');\n}`)
        }
    }
}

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
        emptyOutDir: true,
        // Three.js alone is about 560 kB minified, it can't be split further and is only loaded with the skin pages
        chunkSizeWarningLimit: 600,
        rolldownOptions: {
            output: {
                codeSplitting: {
                    groups: [
                        // Three.js gets a chunk of its own, it is only loaded with the skin pages (lazy routes)
                        {name: 'three', test: /node_modules[\\/]three[\\/]/}
                    ]
                }
            }
        }
    },
    base: './',
})
