import optimizeLocales from '@react-aria/optimize-locales-plugin';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// Port 1420 tetap, karena Tauri membuka alamat ini saat `npm run tauri dev` dan server API
// mengizinkannya lewat CORS.
export default defineConfig({
  plugins: [
    react(),
    // React Aria membawa teks bawaan untuk 34 bahasa; Bahasa Indonesia tidak termasuk. Cukup simpan en-US
    // sebagai cadangan, karena semua label yang terlihat pengguna sudah ditulis sendiri.
    { ...optimizeLocales.vite({ locales: ['en-US'] }), enforce: 'pre' },
  ],
  clearScreen: false,
  server: { port: 1420, strictPort: true },
  preview: { port: 4174, strictPort: true },
  envPrefix: ['VITE_', 'TAURI_ENV_'],
  build: {
    // WebView2 (Windows) dan WebKit (macOS) yang dipakai Tauri 2 sudah modern.
    target: 'es2022',
    sourcemap: false,
  },
  test: {
    include: ['tests/unit/**/*.test.ts'],
  },
});
