// Task 0333: the demo's screens, served from the built files on their own port, talking to the demo's own app.
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

const api = process.env.LEXAVAULT_DEMO_API ?? 'http://localhost:18480';

export default defineConfig({
  root: process.cwd(),
  plugins: [react()],
  preview: {
    host: '127.0.0.1',
    proxy: { '/api': { target: api, changeOrigin: true } },
  },
});
