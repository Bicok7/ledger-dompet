import { useState, type ReactNode } from 'react';
import { BrandMark, ThemeToggle } from '../components/ui';
import { DEFAULT_SERVER } from '../lib/session';

const SERVER_KEY = 'ledger-dompet:server';

/** Alamat server terakhir yang dipakai. Bukan rahasia, jadi cukup localStorage. */
export function useServerAddress(): [string, (value: string) => void] {
  const [server, setServer] = useState(() => {
    try {
      return localStorage.getItem(SERVER_KEY) ?? DEFAULT_SERVER;
    } catch {
      return DEFAULT_SERVER;
    }
  });
  const update = (value: string) => {
    setServer(value);
    try {
      localStorage.setItem(SERVER_KEY, value);
    } catch {
      // Tidak diingat; tetap dipakai sampai aplikasi ditutup.
    }
  };
  return [server, update];
}

/** Normalisasi alamat yang diketik: tanpa garis miring di akhir, dan wajib http atau https. */
export function normalizeServer(input: string): string | null {
  const value = input.trim().replace(/\/+$/, '');
  try {
    const url = new URL(value);
    return url.protocol === 'http:' || url.protocol === 'https:' ? value : null;
  } catch {
    return null;
  }
}

export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div className="auth">
      <section className="auth-side" aria-label="Tentang aplikasi">
        <div className="brand">
          <BrandMark />
          Ledger Dompet
        </div>
        <div>
          <h1>Dompet digital dengan pembukuan yang bisa diperiksa.</h1>
          <ul className="auth-points">
            <li>Setiap transaksi dicatat double-entry. Debit dan kredit selalu seimbang.</li>
            <li>Transfer yang terkirim dua kali tetap tercatat sekali.</li>
            <li>Top up dicocokkan dengan laporan payment gateway setiap malam.</li>
          </ul>
        </div>
        <p>Proyek portofolio. Pembayaran memakai gateway simulasi, tidak ada uang sungguhan.</p>
      </section>
      <main className="auth-main" id="konten">
        <div className="theme-corner">
          <ThemeToggle />
        </div>
        <div className="auth-form">{children}</div>
      </main>
    </div>
  );
}
