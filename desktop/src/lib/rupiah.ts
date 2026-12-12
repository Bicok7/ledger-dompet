const NBSP = ' ';
const MINUS = '−';

// "150000", "150.000", "Rp150.000", "Rp 1.500.000". Titik hanya boleh sebagai pemisah ribuan.
const INPUT = /^\s*(rp\.?)?\s*(\d{1,3}(?:\.\d{3})+|\d+)\s*$/i;

export function groupDigits(value: number): string {
  return Math.abs(Math.trunc(value))
    .toString()
    .replace(/\B(?=(\d{3})+(?!\d))/g, '.');
}

/** 1250000 → "Rp 1.250.000". Spasinya tidak terputus, supaya "Rp" tidak terpisah baris dari angkanya. */
export function formatRupiah(amount: number): string {
  return (amount < 0 ? MINUS : '') + 'Rp' + NBSP + groupDigits(amount);
}

/** Untuk riwayat: "+Rp 150.000" atau "−Rp 150.000". */
export function formatSigned(amount: number): string {
  return (amount >= 0 ? '+' : MINUS) + 'Rp' + NBSP + groupDigits(amount);
}

/**
 * Membaca nominal yang diketik pengguna. Koma ditolak, bukan dibuang, karena "10,5" bisa berarti
 * sepuluh setengah rupiah atau salah ketik "10.500", dan menebak di sini berisiko.
 */
export function parseRupiah(input: string): number | null {
  const match = INPUT.exec(input);
  if (!match?.[2]) return null;
  const digits = match[2].replaceAll('.', '');
  if (digits.length > 15) return null;
  return Number(digits);
}
