import { defineConfig } from 'vite';

// During local development the browser only calls Spring Boot (never FastAPI).
export default defineConfig({
  server: {
    port: 5173,
    strictPort: true,
    proxy: { '/api': { target: 'http://127.0.0.1:8080', changeOrigin: true } },
  },
  preview: {
    port: 5173,
    strictPort: true,
    proxy: { '/api': { target: 'http://127.0.0.1:8080', changeOrigin: true } },
  },
  esbuild: { jsx: 'automatic' },
});
