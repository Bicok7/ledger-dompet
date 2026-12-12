import { expect, test, type Page } from '@playwright/test';
import { loginDemo, menu } from './helpers';

// Bukan test perilaku: menghasilkan gambar di docs/screenshots untuk README.
// Jalankan: SCREENSHOTS=1 npx playwright test screenshots --project=jendela
test.skip(!process.env.SCREENSHOTS, 'Set SCREENSHOTS=1 untuk memperbarui gambar README');

async function shot(page: Page, name: string, scheme: 'light' | 'dark') {
  await page.waitForLoadState('networkidle');
  // Kursor dipindah ke pojok, supaya menu yang terakhir diklik tidak tergambar dalam keadaan hover.
  await page.mouse.move(page.viewportSize()!.width - 1, page.viewportSize()!.height - 1);
  await page.screenshot({ path: `../docs/screenshots/${name}${scheme === 'dark' ? '-gelap' : ''}.png` });
}

for (const scheme of ['light', 'dark'] as const) {
  test(`layar utama (${scheme === 'light' ? 'terang' : 'gelap'})`, async ({ page, browser }) => {
    await page.emulateMedia({ colorScheme: scheme });
    await page.goto('/');
    await expect(page.getByRole('button', { name: 'Masuk sebagai Rina' })).toBeVisible();
    await shot(page, 'masuk', scheme);

    await loginDemo(page);
    await shot(page, 'beranda', scheme);

    await menu(page, 'Riwayat').click();
    await expect(page.locator('.tx').first()).toBeVisible();
    await shot(page, 'riwayat', scheme);

    await page.locator('.tx', { hasText: 'Ke Budi Santoso' }).first().click();
    await expect(page.getByText('Seimbang', { exact: true })).toBeVisible();
    await shot(page, 'detail-jurnal', scheme);

    await menu(page, 'Transfer').click();
    await page.getByLabel('Email penerima').fill('budi@demo.test');
    await page.getByLabel('Nominal', { exact: true }).fill('25.000');
    await page.getByLabel('Catatan (opsional)').fill('Makan malam');
    await page.getByRole('button', { name: 'Lanjut' }).click();
    await expect(page.getByRole('heading', { name: 'Konfirmasi transfer' })).toBeVisible();
    await shot(page, 'konfirmasi-transfer', scheme);

    await menu(page, 'Top up').click();
    await page.getByLabel('Nominal', { exact: true }).fill('150.000');
    const popupPromise = page.waitForEvent('popup');
    await page.getByRole('button', { name: 'Lanjut ke pembayaran' }).click();
    const gateway = await popupPromise;
    await gateway.setViewportSize({ width: 520, height: 760 });
    await gateway.emulateMedia({ colorScheme: scheme });
    await expect(gateway.getByRole('button', { name: 'Bayar Rp 150.000' })).toBeVisible();
    await expect(page.getByText('Menunggu konfirmasi dari payment gateway')).toBeVisible();
    await shot(page, 'status-topup', scheme);
    await shot(gateway, 'gateway-simulasi', scheme);
    // Dibatalkan supaya tidak menumpuk sebagai top up "menunggu" di screenshot berikutnya.
    await gateway.getByRole('button', { name: 'Batalkan pembayaran' }).click();

    const adminContext = await browser.newContext({ viewport: { width: 1240, height: 820 }, colorScheme: scheme });
    const admin = await adminContext.newPage();
    await loginDemo(admin, 'admin');
    await shot(admin, 'admin-buku-besar', scheme);
    await menu(admin, 'Rekonsiliasi').click();
    await expect(admin.getByRole('heading', { level: 1, name: 'Rekonsiliasi' })).toBeVisible();
    await expect(admin.getByRole('table')).toBeVisible();
    await shot(admin, 'admin-rekonsiliasi', scheme);
    await adminContext.close();
  });
}
