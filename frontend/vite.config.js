import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The path the app is served under. '/' locally; the deployment build sets VITE_BASE_PATH (e.g. '/c4/')
// so pages, assets and API calls all live under that prefix behind CloudFront.
const base = process.env.VITE_BASE_PATH || '/';

export default defineConfig({
  base,
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: './src/test/setup.js',
  },
});
