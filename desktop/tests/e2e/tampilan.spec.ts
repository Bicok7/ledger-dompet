import { expect, test, type Page } from '@playwright/test';
import { expectNoA11yViolations, expectNoHorizontalOverflow, loginDemo, menu } from './helpers';

type Screen = { name: string; open: (page: Page) => Promise<void> };

const userScreens: Screen[] = [
  { name: 'beranda', open: (p) => menu(p, 'Beranda').click() },
  { name: 'top up', open: (p) => menu(p, 'Top up').click() },
  { name: 'transfer', open: (p) => menu(p, 'Transfer').click() },
  {
    name: 'transfer dengan error',
    open: async (p) => {
      await menu(p, 'Transfer').click();
      await p.getByRole('button', { name: 'Lanjut' }).click();
      await expect(p.getByText('Isi email penerima.')).toBeVisible();
    },
  },
  {
    name: 'konfirmasi transfer',
    open: async (p) => {
      await menu(p, 'Transfer').click();
      await p.getByLabel('Email penerima').fill('budi@demo.test');
      await p.getByLabel('Nominal', { exact: true }).fill('1.000');
      await p.getByRole('button', { name: 'Lanjut' }).click();
      await expect(p.getByRole('heading', { name: 'Konfirmasi transfer' })).toBeVisible();
    },
  },
  { name: 'riwayat', open: (p) => menu(p, 'Riwayat').click() },
  {
    name: 'detail transaksi',
    open: async (p) => {
      await menu(p, 'Riwayat').click();
      await p.locator('.tx').first().click();
      await expect(p.getByText('Seimbang', { exact: true })).toBeVisible();
    },
  },
  { name: 'token API', open: (p) => menu(p, 'Token API').click() },
];

const adminScreens: Screen[] = [
  { name: 'buku besar', open: (p) => menu(p, 'Buku besar').click() },
  { name: 'rekonsiliasi', open: (p) => menu(p, 'Rekonsiliasi').click() },
  {
    name: 'detail rekonsiliasi',
    open: async (p) => {
      await menu(p, 'Rekonsiliasi').click();
      await p.getByRole('table').getByRole('link').first().click();
      await expect(p.getByRole('heading', { name: 'Selisih' })).toBeVisible();
    },
  },
  { name: 'log webhook', open: (p) => menu(p, 'Log webhook').click() },
];

for (const scheme of ['light', 'dark'] as const) {
  test.describe(`tema ${scheme === 'light' ? 'terang' : 'gelap'}`, () => {
    test.use({ colorScheme: scheme });

    test('layar masuk dan daftar', async ({ page }) => {
      await page.goto('/');
      await expect(page.getByRole('button', { name: 'Masuk sebagai Rina' })).toBeVisible();
      await expectNoA11yViolations(page, 'masuk');
      await expectNoHorizontalOverflow(page, 'masuk');
      await page.getByRole('link', { name: 'Daftar' }).click();
      await expectNoA11yViolations(page, 'daftar');
    });

    test('semua layar pengguna', async ({ page }) => {
      await loginDemo(page);
      for (const screen of userScreens) {
        await screen.open(page);
        await page.waitForLoadState('networkidle');
        await expectNoA11yViolations(page, screen.name);
        await expectNoHorizontalOverflow(page, screen.name);
      }
    });

    test('semua layar admin', async ({ page }) => {
      await loginDemo(page, 'admin');
      for (const screen of adminScreens) {
        await screen.open(page);
        await page.waitForLoadState('networkidle');
        await expectNoA11yViolations(page, screen.name);
        await expectNoHorizontalOverflow(page, screen.name);
      }
    });

    test('halaman bayar gateway simulasi', async ({ page }) => {
      await loginDemo(page);
      await menu(page, 'Top up').click();
      await page.getByLabel('Nominal', { exact: true }).fill('10.000');
      const popupPromise = page.waitForEvent('popup');
      await page.getByRole('button', { name: 'Lanjut ke pembayaran' }).click();
      const gateway = await popupPromise;
      await expect(gateway.getByRole('button', { name: 'Bayar Rp 10.000' })).toBeVisible();
      await expectNoA11yViolations(gateway, 'gateway');
      await gateway.getByRole('button', { name: 'Batalkan pembayaran' }).click();
      // Gateway mengirim notifikasi "cancel"; status top up berubah tanpa aplikasi menyentuh halaman gateway.
      await expect(page.getByRole('alert').filter({ hasText: 'Top up tidak jadi' })).toBeVisible();
    });
  });
}

test('pilihan tema manual bertahan setelah aplikasi dibuka ulang', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'light' });
  await loginDemo(page);
  await page.getByRole('button', { name: 'Pakai tema gelap' }).click();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

  await page.reload();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  await expect(page.getByRole('button', { name: 'Pakai tema terang' })).toBeVisible();
  const background = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);
  expect(background).toBe('rgb(0, 0, 0)');
});

test('bisa dipakai dengan keyboard: lompat ke isi dan menu sidebar', async ({ page }) => {
  await loginDemo(page);
  await page.keyboard.press('Tab');
  await expect(page.getByRole('link', { name: 'Langsung ke isi' })).toBeFocused();
  await page.keyboard.press('Tab');
  await expect(menu(page, 'Beranda')).toBeFocused();
  await page.keyboard.press('Tab');
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { level: 1, name: 'Top up' })).toBeVisible();
  await expect(menu(page, 'Top up')).toHaveAttribute('aria-current', 'page');
});
