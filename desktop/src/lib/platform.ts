import { invoke, isTauri } from '@tauri-apps/api/core';
import type { Me } from './api';

/**
 * Bagian yang beda antara aplikasi desktop (Tauri) dan browser biasa. Tampilan aplikasinya sama;
 * browser dipakai untuk test E2E dan untuk `npm run dev` tanpa Tauri.
 */

export type StoredSession = { server: string; token: string; user: Me };

const BROWSER_KEY = 'ledger-dompet:sesi';

const inDesktopApp = isTauri();

/** Di desktop, token sesi disimpan di Windows Credential Manager / Keychain macOS lewat perintah Rust. */
export async function loadSession(): Promise<StoredSession | null> {
  if (inDesktopApp) return invoke<StoredSession | null>('baca_sesi');
  try {
    const raw = sessionStorage.getItem(BROWSER_KEY);
    return raw ? (JSON.parse(raw) as StoredSession) : null;
  } catch {
    return null;
  }
}

export async function saveSession(session: StoredSession): Promise<void> {
  if (inDesktopApp) return invoke('simpan_sesi', { sesi: session });
  try {
    sessionStorage.setItem(BROWSER_KEY, JSON.stringify(session));
  } catch {
    // Tanpa penyimpanan, sesi tetap berlaku sampai jendela ditutup.
  }
}

export async function clearSession(): Promise<void> {
  if (inDesktopApp) return invoke('hapus_sesi');
  try {
    sessionStorage.removeItem(BROWSER_KEY);
  } catch {
    // Tidak ada yang perlu dihapus.
  }
}

// Alamat bayar dan jendelanya diingat selama aplikasi terbuka, supaya halaman status top up
// bisa membuka ulang atau menutupnya. Server tidak menyimpan alamat bayar dari gateway.
const paymentUrls = new Map<string, string>();
const paymentWindows = new Map<string, () => void>();

export function rememberPaymentUrl(orderId: string, url: string): void {
  paymentUrls.set(orderId, url);
}

export function paymentUrlFor(orderId: string): string | undefined {
  return paymentUrls.get(orderId);
}

/**
 * Membuka halaman bayar gateway di jendela terpisah. Di desktop ini jendela Tauri baru yang tidak punya
 * akses ke perintah aplikasi (capabilities/default.json hanya berlaku untuk jendela utama); di browser, popup biasa.
 */
export async function openPaymentWindow(orderId: string): Promise<void> {
  const url = paymentUrls.get(orderId);
  if (!url) return;
  if (inDesktopApp) {
    const { WebviewWindow } = await import('@tauri-apps/api/webviewWindow');
    const label = `bayar-${orderId.replace(/[^a-zA-Z0-9]/g, '').slice(-12)}`;
    const existing = await WebviewWindow.getByLabel(label);
    if (existing) {
      await existing.setFocus();
      return;
    }
    const created = new WebviewWindow(label, {
      url,
      title: 'Bayar top up · Gateway Simulasi',
      width: 520,
      height: 760,
      center: true,
    });
    paymentWindows.set(orderId, () => void created.close());
    return;
  }
  const popup = window.open(url, `bayar-${orderId}`, 'popup,width=520,height=760');
  paymentWindows.set(orderId, () => popup?.close());
}

/** Dipanggil setelah top up lunas atau gagal: jendela bayar tidak dibutuhkan lagi. */
export function closePaymentWindow(orderId: string): void {
  paymentWindows.get(orderId)?.();
  paymentWindows.delete(orderId);
}
