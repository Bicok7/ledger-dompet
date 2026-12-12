import { expect, test, type Page } from '@playwright/test';
import { balanceOnHome, loginDemo, menu } from './helpers';

test.beforeEach(async ({ page }) => {
  await loginDemo(page);
});

async function fillTransfer(page: Page, email: string, amount: string, note: string) {
  await menu(page, 'Transfer').click();
  await page.getByLabel('Email penerima').fill(email);
  await page.getByLabel('Nominal', { exact: true }).fill(amount);
  await page.getByLabel('Catatan (opsional)').fill(note);
  await page.getByRole('button', { name: 'Lanjut' }).click();
}

async function countInHistory(page: Page, note: string): Promise<number> {
  await menu(page, 'Riwayat').click();
  await expect(page.locator('.tx').first()).toBeVisible();
  return page.locator('.tx', { hasText: note }).count();
}

test('transfer dua langkah sampai jurnal seimbang', async ({ page }) => {
  const before = await balanceOnHome(page);

  await fillTransfer(page, 'budi@demo.test', '25.000', 'Makan malam');
  await expect(page.getByRole('heading', { name: 'Konfirmasi transfer' })).toBeVisible();
  await expect(page.getByText('Budi Santoso')).toBeVisible();
  await page.getByRole('button', { name: 'Kirim Rp 25.000' }).click();

  await expect(page.getByRole('status').filter({ hasText: 'Transfer terkirim' })).toBeVisible();
  await expect(page.getByRole('heading', { level: 1, name: 'Transfer keluar' })).toBeVisible();
  await expect(page.getByText('Seimbang', { exact: true })).toBeVisible();
  const journal = page.getByRole('table');
  await expect(journal.getByRole('row', { name: /Dompet Rina Wulandari .*Rp 25\.000/ })).toBeVisible();
  await expect(journal.getByRole('row', { name: /Dompet Budi Santoso .*Rp 25\.000/ })).toBeVisible();

  expect(await balanceOnHome(page)).toBe(before - 25_000);
});

test('klik kirim berkali-kali tetap satu transfer', async ({ page }) => {
  const note = `Klik ganda ${Date.now()}`;
  await fillTransfer(page, 'sari@demo.test', '3.000', note);
  const send = page.getByRole('button', { name: 'Kirim Rp 3.000' });
  await expect(send).toBeVisible();
  // Tiga klik secepatnya, tanpa menunggu tombol berubah.
  await send.evaluate((button: HTMLButtonElement) => {
    button.click();
    button.click();
    button.click();
  });

  await expect(page.getByRole('heading', { level: 1, name: 'Transfer keluar' })).toBeVisible();
  expect(await countInHistory(page, note)).toBe(1);
});

test('koneksi putus setelah server menerima transfer: kirim lagi tidak membuat transfer dobel', async ({ page }) => {
  const note = `Koneksi putus ${Date.now()}`;
  const before = await balanceOnHome(page);
  await fillTransfer(page, 'budi@demo.test', '7.000', note);

  // Permintaan pertama sampai ke server dan diproses, tapi jawabannya tidak pernah sampai ke aplikasi.
  let reachedServer = false;
  await page.route(
    '**/api/v1/transfers',
    async (route) => {
      await route.fetch();
      reachedServer = true;
      await route.abort('connectionreset');
    },
    { times: 1 },
  );

  await page.getByRole('button', { name: 'Kirim Rp 7.000' }).click();
  await expect(page.getByText('Koneksi terputus saat mengirim')).toBeVisible();
  expect(reachedServer).toBe(true);

  const replay = page.waitForResponse('**/api/v1/transfers');
  await page.getByRole('button', { name: 'Kirim lagi' }).click();
  expect((await replay).headers()['idempotent-replayed']).toBe('true');
  await expect(page.getByRole('status').filter({ hasText: 'Transfer terkirim' })).toBeVisible();

  expect(await countInHistory(page, note)).toBe(1);
  expect(await balanceOnHome(page)).toBe(before - 7_000);
});

test('transfer ditolak sebelum konfirmasi: saldo kurang, penerima tidak ada, kirim ke diri sendiri', async ({
  page,
}) => {
  await fillTransfer(page, 'budi@demo.test', '9.000.000', '');
  await expect(page.getByText(/^Saldo tidak cukup\. Saldo sekarang Rp/)).toBeVisible();
  await expect(page.getByLabel('Nominal', { exact: true })).toHaveAttribute('aria-invalid', 'true');

  await page.getByLabel('Nominal', { exact: true }).fill('10.000');
  await page.getByLabel('Email penerima').fill('tidak.ada@demo.test');
  await page.getByRole('button', { name: 'Lanjut' }).click();
  await expect(page.getByText('Tidak ada pengguna dengan email itu.')).toBeVisible();

  await page.getByLabel('Email penerima').fill('RINA@demo.test');
  await page.getByRole('button', { name: 'Lanjut' }).click();
  await expect(page.getByText('Tidak bisa transfer ke dompet sendiri.')).toBeVisible();

  await page.getByLabel('Nominal', { exact: true }).fill('10,5');
  await page.getByRole('button', { name: 'Lanjut' }).click();
  await expect(page.getByText('Tulis nominal dengan angka saja, misalnya 150000 atau 150.000.')).toBeVisible();
});

test('top up normal: saldo bertambah setelah gateway mengabari lewat webhook', async ({ page }) => {
  const before = await balanceOnHome(page);
  await menu(page, 'Top up').click();
  await page.getByRole('button', { name: 'Rp 100.000' }).click();
  await expect(page.getByLabel('Nominal', { exact: true })).toHaveValue('100.000');

  const popupPromise = page.waitForEvent('popup');
  await page.getByRole('button', { name: 'Lanjut ke pembayaran' }).click();
  const gateway = await popupPromise;
  await expect(page.getByRole('heading', { name: 'Status top up' })).toBeVisible();
  await expect(page.getByText('Menunggu pembayaran')).toBeVisible();

  await expect(gateway.getByText('Rp 100.000', { exact: true })).toBeVisible();
  await gateway.getByRole('button', { name: 'Bayar Rp 100.000' }).click();

  // Aplikasi tidak diberi tahu oleh halaman gateway; status berubah karena webhook sampai ke server.
  await expect(page.getByRole('status').filter({ hasText: 'Saldo bertambah Rp 100.000' })).toBeVisible();
  await expect(page.getByText('Dibukukan lewat notifikasi gateway.')).toBeVisible();
  await expect.poll(() => gateway.isClosed(), { message: 'jendela bayar ditutup otomatis' }).toBe(true);
  expect(await balanceOnHome(page)).toBe(before + 100_000);
});

test('top up dengan webhook hilang: selesai lewat cek status ke gateway', async ({ page }) => {
  await menu(page, 'Top up').click();
  await page.getByLabel('Nominal', { exact: true }).fill('55000');
  const popupPromise = page.waitForEvent('popup');
  await page.getByRole('button', { name: 'Lanjut ke pembayaran' }).click();
  const gateway = await popupPromise;

  await gateway.getByLabel(/Notifikasi hilang/).check();
  await gateway.getByRole('button', { name: 'Bayar Rp 55.000' }).click();
  await expect(gateway.getByText('Pembayaran diterima.')).toBeVisible();

  // Tidak ada webhook: status tetap menunggu walau aplikasi terus bertanya ke server.
  await page.waitForTimeout(2_500);
  await expect(page.getByText('Menunggu pembayaran')).toBeVisible();

  await page.getByRole('button', { name: 'Cek status ke gateway' }).click();
  await expect(page.getByRole('status').filter({ hasText: 'Saldo bertambah Rp 55.000' })).toBeVisible();
  await expect(page.getByText('Dibukukan lewat cek status manual.')).toBeVisible();
  await page.getByRole('link', { name: 'Lihat jurnal' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Top up' })).toBeVisible();
  await expect(page.getByText('Seimbang', { exact: true })).toBeVisible();
});

test('nominal top up di luar batas ditolak sebelum membuat tagihan', async ({ page }) => {
  await menu(page, 'Top up').click();
  await page.getByLabel('Nominal', { exact: true }).fill('5.000');
  await page.getByRole('button', { name: 'Lanjut ke pembayaran' }).click();
  await expect(page.getByText('Nominal top up harus antara Rp 10.000 dan Rp 10.000.000.')).toBeVisible();
});

test('riwayat bisa difilter uang masuk dan keluar', async ({ page }) => {
  await menu(page, 'Riwayat').click();
  await expect(page.locator('.tx').first()).toBeVisible();

  await page.getByRole('radio', { name: 'Masuk', exact: true }).click();
  await expect(page.locator('.tx').first()).toBeVisible();
  for (const amount of await page.locator('.tx-amount > span').allInnerTexts()) expect(amount).toMatch(/^\+/);

  await page.getByRole('radio', { name: 'Keluar', exact: true }).click();
  await expect(page.locator('.tx').first()).toBeVisible();
  for (const amount of await page.locator('.tx-amount > span').allInnerTexts()) expect(amount).toMatch(/^−/);
});

test('token API tampil sekali saat dibuat, lalu bisa dicabut', async ({ page }) => {
  await menu(page, 'Token API').click();
  await page.getByRole('button', { name: 'Buat token' }).click();
  await expect(page.getByText(/Beri nama token/)).toBeVisible();

  await page.getByLabel('Nama token').fill('Skrip laporan');
  await page.getByRole('button', { name: 'Buat token' }).click();
  const secret = page.locator('.secret code');
  await expect(secret).toHaveText(/^ldk_/);
  const token = await secret.innerText();

  const row = page.getByRole('row', { name: /Skrip laporan/ });
  await expect(row).toContainText(token.slice(0, 10));
  await expect(row).not.toContainText(token);

  await page.reload();
  await expect(page.locator('.secret')).toHaveCount(0);

  await page.getByRole('button', { name: 'Cabut token Skrip laporan' }).first().click();
  // Pencabutan minta konfirmasi di dialog dulu.
  const dialog = page.getByRole('alertdialog', { name: /Cabut token Skrip laporan/ });
  await dialog.getByRole('button', { name: 'Cabut token', exact: true }).click();
  await expect(dialog).toHaveCount(0);
  await expect(page.getByText('Token dicabut dan tidak bisa dipakai lagi.')).toBeVisible();
});
