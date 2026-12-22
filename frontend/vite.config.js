import { defineConfig } from 'vite';
import { demoApi } from './demo/api.js';

export default defineConfig(({ command, mode }) => {
  const demo = command === 'serve' && mode === 'demo';
  return {
    plugins: demo ? [demoApi()] : [],
    define: { 'import.meta.env.VITE_DEMO': JSON.stringify(demo) },
    server: {
      port: 5173,
      strictPort: true,
      proxy: demo ? {} : { '/api': 'http://127.0.0.1:8080' },
    },
  };
});
