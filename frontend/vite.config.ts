/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      // All API calls go through the gateway, exactly as in production.
      // MAILPILOT_GATEWAY: another address when port 9080 is taken on this machine.
      '/api': {
        target: process.env.MAILPILOT_GATEWAY ?? 'http://localhost:9080',
        changeOrigin: true,
      },
      // Media library images: signed public links (/media/{uuid}/...), served by the gateway like in
      // production. Only those: /media and /media/deleted are the app's own pages.
      // The unsubscribe page of campaign emails (audience-service), through the gateway.
      '/unsubscribe/': {
        target: process.env.MAILPILOT_GATEWAY ?? 'http://localhost:9080',
        changeOrigin: true,
      },
      // Open and click tracking of campaign emails (delivery-service, T-02), through the gateway.
      '/t/': {
        target: process.env.MAILPILOT_GATEWAY ?? 'http://localhost:9080',
        changeOrigin: true,
        xfwd: true,
      },
      '^/media/[0-9a-fA-F-]{36}/': {
        target: process.env.MAILPILOT_GATEWAY ?? 'http://localhost:9080',
        changeOrigin: true,
      },
    },
  },
  build: {
    rollupOptions: {
      output: {
        // React and Ant Design in their own long-cached chunks, apart from the app's code.
        manualChunks: {
          react: ['react', 'react-dom', 'react-router-dom'],
          antd: ['antd', 'dayjs'],
        },
      },
    },
    // Three single libraries are above Vite's 500 kB hint: Ant Design (about 1.3 MB, the UI of every
    // page, cached in its own chunk) and the email editors' GrapesJS (about 2.4 MB) and MJML (about
    // 1.2 MB), which load only on the builder and code editor pages (lazy routes, coding-standards
    // 12.6). The limit sits just above the largest of them; the app's own chunks stay small.
    chunkSizeWarningLimit: 2500,
  },
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    // Ant Design renders a lot in jsdom; screen tests need more than the 5 s default.
    testTimeout: 20_000,
  },
});
