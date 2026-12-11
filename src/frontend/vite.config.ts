import { defineConfig } from 'vite'
import tailwindcss from '@tailwindcss/vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
    plugins: [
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
