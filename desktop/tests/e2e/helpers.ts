import AxeBuilder from '@axe-core/playwright';
import { expect, type Page } from '@playwright/test';

export async function loginDemo(page: Page, role: 'user' | 'admin' = 'user') {
  await page.goto('/');
  await page.getByRole('button', { name: role === 'user' ? 'Masuk sebagai Rina' : 'Masuk sebagai admin' }).click();
  await expect(
    page.getByRole('heading', { level: 1, name: role === 'user' ? 'Halo, Rina' : 'Buku besar' }),
  ).toBeVisible();
}

/** Menu di sidebar. Beranda juga punya tombol "Top up" dan "Transfer", jadi pencarian dibatasi ke navigasi. */
export function menu(page: Page, name: string) {
  return page.getByRole('navigation').getByRole('link', { name, exact: true });
}

/** "Rp 1.250.000" → 1250000 */
function rupiahToNumber(text: string): number {
  return Number(text.replace(/[^\d]/g, ''));
}

export async function balanceOnHome(page: Page): Promise<number> {
  await menu(page, 'Beranda').click();
  const amount = page.locator('.hero-amount');
  await expect(amount).toBeVisible();
  return rupiahToNumber(await amount.innerText());
}

export async function expectNoA11yViolations(page: Page, label: string) {
  const result = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
  const summary = result.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(', ')}`);
  expect(summary, `pelanggaran axe di ${label}`).toEqual([]);
}

/** Tidak ada yang bisa digeser ke samping: baik halaman maupun area isi yang punya scroll sendiri. */
export async function expectNoHorizontalOverflow(page: Page, label: string) {
  const overflow = await page.evaluate(() => {
    const elements = [document.documentElement, ...document.querySelectorAll<HTMLElement>('.content, .auth-main')];
    return elements.filter((el) => el.scrollWidth > el.clientWidth + 1).map((el) => el.className || el.tagName);
  });
  expect(overflow, `scroll horizontal di ${label}`).toEqual([]);
}
