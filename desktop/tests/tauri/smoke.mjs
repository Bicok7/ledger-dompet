/**
 * Uji asap untuk aplikasi desktop hasil build (bukan versi browser): dijalankan lewat tauri-driver (WebDriver)
 * di atas WebView2. Memeriksa hal yang tidak bisa diuji di Chromium biasa:
 *   - CORS dari origin http://tauri.localhost ke server API,
 *   - token sesi tersimpan di Windows Credential Manager dan bertahan setelah aplikasi ditutup,
 *   - jendela bayar gateway tidak bisa memanggil perintah aplikasi,
 *   - keluar menghapus token dari Credential Manager.
 *
 * Syarat: Windows, server API di http://localhost:8090 dengan DEMO_ENABLED=true, `npm run tauri build`,
 * `cargo install tauri-driver`, dan msedgedriver yang versinya sama dengan WebView2 (EDGE_DRIVER).
 * Jalankan: node tests/tauri/smoke.mjs
 */
import { execSync, spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { setTimeout as sleep } from 'node:timers/promises';

const APP = resolve(import.meta.dirname, '../../src-tauri/target/release/ledger-dompet.exe');
const EDGE_DRIVER = process.env.EDGE_DRIVER ?? 'msedgedriver.exe';
const DRIVER = 'http://127.0.0.1:4444';
const ELEMENT = 'element-6066-11e4-a52f-4ad5beb7dc0c';
const SHOTS = resolve(import.meta.dirname, '../../../docs/screenshots');

let passed = 0;
function check(condition, message) {
  if (!condition) throw new Error(`GAGAL: ${message}`);
  passed += 1;
  console.log(`  ok  ${message}`);
}

async function wd(method, path, body) {
  const response = await fetch(DRIVER + path, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const json = await response.json();
  if (!response.ok) throw new Error(`${method} ${path}: ${JSON.stringify(json.value)}`);
  return json.value;
}

class App {
  static async launch() {
    const session = await wd('POST', '/session', {
      capabilities: { alwaysMatch: { browserName: 'wry', 'tauri:options': { application: APP } } },
    });
    return new App(session.sessionId);
  }

  constructor(id) {
    this.id = id;
  }

  async find(xpath, timeout = 15_000) {
    const until = Date.now() + timeout;
    for (;;) {
      try {
        const found = await wd('POST', `/session/${this.id}/elements`, { using: 'xpath', value: xpath });
        // msedgedriver kadang memakai kunci lama "ELEMENT" alih-alih kunci W3C.
        if (found.length > 0) return found[0][ELEMENT] ?? Object.values(found[0])[0];
      } catch {
        // Halaman sedang berganti; coba lagi.
      }
      if (Date.now() > until) throw new Error(`Tidak menemukan ${xpath}`);
      await sleep(250);
    }
  }

  async click(xpath) {
    await wd('POST', `/session/${this.id}/element/${await this.find(xpath)}/click`, {});
  }

  async type(xpath, text) {
    await wd('POST', `/session/${this.id}/element/${await this.find(xpath)}/value`, { text });
  }

  async run(script, ...args) {
    return wd('POST', `/session/${this.id}/execute/async`, { script, args });
  }

  async screenshot(name) {
    const png = await wd('GET', `/session/${this.id}/screenshot`);
    writeFileSync(resolve(SHOTS, `${name}.png`), Buffer.from(png, 'base64'));
  }

  async windows() {
    return wd('GET', `/session/${this.id}/window/handles`);
  }

  async switchTo(handle) {
    await wd('POST', `/session/${this.id}/window`, { handle });
  }

  async quit() {
    await wd('DELETE', `/session/${this.id}`);
  }
}

const button = (text) => `//button[normalize-space()='${text}']`;
const heading = (text) => `//h1[normalize-space()='${text}']`;
const menu = (text) => `//nav//a[normalize-space()='${text}']`;
const storedInCredentialManager = () =>
  execSync('cmdkey /list', { encoding: 'utf8' }).includes('id.portofolio.ledger-dompet');

// Mulai dari keadaan belum masuk. Kalau percobaan sebelumnya gagal di tengah, sesinya masih tersimpan.
if (storedInCredentialManager()) execSync('cmdkey /delete:sesi.id.portofolio.ledger-dompet');

const driver = spawn('tauri-driver', ['--native-driver', EDGE_DRIVER], { stdio: 'ignore' });
await sleep(1_500);

try {
  console.log('Aplikasi pertama kali dibuka');
  let app = await App.launch();
  await app.click(button('Masuk sebagai Rina'));
  await app.find(heading('Halo, Rina'));
  check(true, 'login demo lewat API dari origin WebView (CORS diizinkan)');

  const storage = await app.run(
    `const done = arguments[arguments.length - 1];
     done({ tauri: typeof window.__TAURI_INTERNALS__, session: sessionStorage.length, local: Object.keys(localStorage) });`,
  );
  check(storage.tauri === 'object', 'berjalan di dalam Tauri, bukan browser');
  check(storage.session === 0 && !storage.local.some((k) => k.includes('sesi')), 'token tidak disimpan di web storage');
  check(storedInCredentialManager(), 'token sesi tersimpan di Windows Credential Manager');
  await app.screenshot('aplikasi-desktop');
  await app.quit();

  console.log('Aplikasi dibuka ulang');
  app = await App.launch();
  await app.find(heading('Halo, Rina'));
  check(true, 'sesi dipulihkan dari Credential Manager tanpa login ulang');

  console.log('Top up lewat jendela gateway');
  await app.click(menu('Top up'));
  await app.type(`//input[@id='nominal']`, '50000');
  const before = await app.windows();
  await app.click(button('Lanjut ke pembayaran'));
  await app.find(heading('Status top up'));
  let gateway;
  for (let i = 0; i < 40 && !gateway; i += 1) {
    gateway = (await app.windows()).find((h) => !before.includes(h));
    if (!gateway) await sleep(250);
  }
  check(gateway !== undefined, 'jendela bayar gateway terbuka sebagai jendela terpisah');
  const main = before[0];
  await app.switchTo(gateway);
  // Nominal di halaman gateway memakai spasi tidak terputus, yang tidak dinormalkan oleh XPath.
  const pay = "//button[starts-with(normalize-space(), 'Bayar')]";
  await app.find(pay);
  const ipc = await app.run(
    `const done = arguments[arguments.length - 1];
     const ipc = window.__TAURI_INTERNALS__;
     if (!ipc) { done('tidak ada IPC'); return; }
     ipc.invoke('baca_sesi').then(() => done('BOCOR'), (e) => done('ditolak: ' + e));`,
  );
  check(ipc !== 'BOCOR', `halaman gateway tidak bisa membaca sesi (${ipc})`);
  await app.click(pay);
  await app.switchTo(main);
  await app.find(`//*[contains(normalize-space(), 'Saldo bertambah Rp')]`, 20_000);
  check(true, 'saldo bertambah setelah webhook diterima server');

  console.log('Keluar');
  await app.click(button('Keluar'));
  await app.find(`//h2[normalize-space()='Masuk']`);
  check(!storedInCredentialManager(), 'token dihapus dari Credential Manager setelah keluar');
  await app.quit();

  console.log(`\n${passed} pemeriksaan lolos`);
} finally {
  driver.kill();
}
