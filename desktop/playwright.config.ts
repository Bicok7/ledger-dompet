import { defineConfig, devices } from '@playwright/test';

const SERVER_PORT = 8091;
const APP_PORT = 4174;

/**
 * Tampilan aplikasi desktop diuji di Chromium (mesin yang sama dengan WebView2 di Windows), terhubung
 * ke server API sungguhan dengan Postgres. Bagian khusus Tauri (penyimpanan token di Credential Manager,
 * jendela bayar) punya jalur browser sendiri di src/lib/platform.ts dan diuji terpisah di Rust.
 *
 * Satu worker: semua test memakai akun demo yang sama, dan urutannya memengaruhi saldo.
 */
export default defineConfig({
  testDir: 'tests/e2e',
  fullyParallel: false,
  workers: 1,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? 'github' : 'list',
  timeout: 30_000,
  expect: { timeout: 10_000 },
  use: {
    baseURL: `http://localhost:${APP_PORT}`,
    locale: 'id-ID',
    timezoneId: 'Asia/Jakarta',
    trace: 'retain-on-failure',
  },
  projects: [
    // Ukuran awal jendela aplikasi (tauri.conf.json).
    { name: 'jendela', use: { ...devices['Desktop Chrome'], viewport: { width: 1240, height: 820 } } },
    // Ukuran jendela terkecil yang diizinkan; cukup untuk memeriksa tata letak dan aksesibilitas.
    {
      name: 'jendela-kecil',
      use: { ...devices['Desktop Chrome'], viewport: { width: 960, height: 640 } },
      testMatch: /tampilan\.spec\.ts/,
    },
  ],
  webServer: [
    {
      command: 'node tests/e2e/start-server.mjs',
      url: `http://localhost:${SERVER_PORT}/actuator/health/readiness`,
      timeout: 120_000,
      reuseExistingServer: false,
      stdout: 'ignore',
    },
    {
      // Folder terpisah dari dist/, supaya tidak tertukar dengan build untuk `tauri build` (yang memakai server 8090).
      command: `npx vite build --outDir dist-e2e && npx vite preview --outDir dist-e2e --port ${APP_PORT} --strictPort`,
      url: `http://localhost:${APP_PORT}`,
      timeout: 120_000,
      reuseExistingServer: !process.env.CI,
      env: { VITE_SERVER_URL: `http://localhost:${SERVER_PORT}` },
    },
  ],
});
