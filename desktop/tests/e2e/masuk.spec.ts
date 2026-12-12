import { expect, test } from '@playwright/test';
import { loginDemo } from './helpers';

test('masuk dengan akun demo, bertahan setelah dimuat ulang, lalu keluar', async ({ page }) => {
  await loginDemo(page);
  await expect(page.locator('.hero-amount')).toContainText('Rp');

  await page.reload();
  await expect(page.getByRole('heading', { level: 1, name: 'Halo, Rina' })).toBeVisible();

  await page.getByRole('button', { name: 'Keluar' }).click();
  await expect(page.getByRole('heading', { name: 'Masuk' })).toBeVisible();
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Masuk' })).toBeVisible();
});

test('kata sandi salah ditandai di form tanpa menyebut email mana yang terdaftar', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('Email').fill('rina@demo.test');
  await page.getByLabel('Kata sandi').fill('bukan-kata-sandinya');
  await page.getByRole('button', { name: 'Masuk', exact: true }).click();

  await expect(page.getByRole('alert')).toHaveText('Email atau kata sandi salah.');
  await expect(page.getByLabel('Kata sandi')).toHaveAttribute('aria-invalid', 'true');
});

test('daftar akun baru: validasi per field, lalu langsung masuk dengan saldo nol', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('link', { name: 'Daftar' }).click();
  await expect(page.getByRole('heading', { name: 'Buat akun' })).toBeVisible();

  await page.getByLabel('Nama').fill('Dewi Anggraini');
  await page.getByLabel('Email').fill('rina@demo.test');
  await page.getByLabel('Kata sandi').fill('pendek');
  await page.getByRole('button', { name: 'Buat akun' }).click();
  await expect(page.getByText('Kata sandi minimal 10 karakter.')).toBeVisible();

  await page.getByLabel('Kata sandi').fill('kata-sandi-panjang');
  await page.getByRole('button', { name: 'Buat akun' }).click();
  await expect(page.getByText('Email ini sudah terdaftar. Silakan masuk.')).toBeVisible();

  await page.getByLabel('Email').fill(`dewi.${Date.now()}@contoh.id`);
  await page.getByRole('button', { name: 'Buat akun' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Halo, Dewi' })).toBeVisible();
  await expect(page.locator('.hero-amount')).toHaveText('Rp 0');
  await expect(page.getByText('Belum ada transaksi. Mulai dengan top up saldo.')).toBeVisible();
});

test('server tidak bisa dihubungi: pesan jelas, alamat server bisa diganti', async ({ page }) => {
  await page.goto('/');
  await page.getByText(/^Server: /).click();
  await page.getByLabel('Alamat server API').fill('http://localhost:9');
  await page.getByRole('button', { name: 'Ganti server' }).click();

  await expect(page.getByText('Server localhost:9 tidak bisa dihubungi')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Masuk sebagai Rina' })).toHaveCount(0);

  await page.getByLabel('Alamat server API').fill('bukan alamat');
  await page.getByRole('button', { name: 'Ganti server' }).click();
  await expect(page.getByText('Tulis alamat lengkap, misalnya http://localhost:8090.')).toBeVisible();

  await page.getByLabel('Alamat server API').fill('http://localhost:8091/');
  await page.getByRole('button', { name: 'Ganti server' }).click();
  await expect(page.getByRole('button', { name: 'Masuk sebagai Rina' })).toBeVisible();
});
