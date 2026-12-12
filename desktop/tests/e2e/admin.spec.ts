import { expect, test } from '@playwright/test';
import { loginDemo, menu } from './helpers';

test('pengguna biasa tidak melihat menu admin', async ({ page }) => {
  await loginDemo(page);
  await expect(menu(page, 'Buku besar')).toHaveCount(0);
  await page.goto('/#/admin/buku-besar');
  await expect(page.getByRole('heading', { name: 'Layar tidak ditemukan' })).toBeVisible();
});

test('rekonsiliasi membukukan top up yang webhook-nya hilang, buku besar tetap seimbang', async ({ page }) => {
  await loginDemo(page, 'admin');
  await expect(page.getByText('Semua pemeriksaan lolos')).toBeVisible();

  await menu(page, 'Rekonsiliasi').click();
  // Nilai awal tanggal adalah kemarin: data demo menyimpan satu top up kemarin malam yang webhook-nya hilang.
  await page.getByRole('button', { name: 'Jalankan rekonsiliasi' }).click();

  await expect(
    page.getByRole('row', { name: /TOPUP-.*Ada di gateway, belum di buku.*Rp 200\.000.*Dibukukan otomatis/ }),
  ).toBeVisible();
  await expect(page.getByText('1 dibukukan otomatis')).toBeVisible();

  // Dijalankan lagi untuk tanggal yang sama: tidak ada yang dibukukan dua kali.
  await menu(page, 'Rekonsiliasi').click();
  await page.getByRole('button', { name: 'Jalankan rekonsiliasi' }).click();
  await expect(page.getByText('Tidak ada selisih. Semua top up di buku cocok dengan laporan gateway.')).toBeVisible();

  await menu(page, 'Buku besar').click();
  await expect(page.getByText('Semua pemeriksaan lolos')).toBeVisible();
});

test('tanggal rekonsiliasi di masa depan ditolak', async ({ page }) => {
  await loginDemo(page, 'admin');
  await menu(page, 'Rekonsiliasi').click();
  // Tanggal diketik per bagian (hari, bulan, tahun) seperti di pemilih tanggal biasa.
  await page.locator('.date-segment[data-type="day"]').click();
  await page.keyboard.type('01012099');
  await page.getByRole('button', { name: 'Jalankan rekonsiliasi' }).click();
  await expect(page.getByText('Tanggal tidak boleh di masa depan.')).toBeVisible();
});

test('notifikasi dobel tercatat di log webhook tapi hanya dibukukan sekali', async ({ page, browser }) => {
  await loginDemo(page);
  await menu(page, 'Top up').click();
  await page.getByLabel('Nominal', { exact: true }).fill('12.000');
  const popupPromise = page.waitForEvent('popup');
  await page.getByRole('button', { name: 'Lanjut ke pembayaran' }).click();
  const gateway = await popupPromise;
  await gateway.getByLabel(/Notifikasi dobel/).check();
  await gateway.getByRole('button', { name: 'Bayar Rp 12.000' }).click();
  await expect(page.getByRole('status').filter({ hasText: 'Saldo bertambah Rp 12.000' })).toBeVisible();
  const orderId = await page.locator('.facts dd.mono').innerText();

  const adminContext = await browser.newContext();
  const admin = await adminContext.newPage();
  await loginDemo(admin, 'admin');
  await menu(admin, 'Log webhook').click();
  const rows = admin.getByRole('row', { name: new RegExp(orderId) });
  await expect(rows).toHaveCount(2);
  await expect(rows.filter({ hasText: 'Dibukukan' }).filter({ hasNotText: 'Sudah' })).toHaveCount(1);
  await expect(rows.filter({ hasText: 'Sudah dibukukan, diabaikan' })).toHaveCount(1);
  await adminContext.close();
});
