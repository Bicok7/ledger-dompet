import { describe, expect, it } from 'vitest';
import { formatRupiah, formatSigned, parseRupiah } from '../../src/lib/rupiah';

const NBSP = ' ';

describe('formatRupiah', () => {
  it.each([
    [0, 'Rp 0'],
    [999, 'Rp 999'],
    [1_000, 'Rp 1.000'],
    [1_250_000, 'Rp 1.250.000'],
    [-150_000, '−Rp 150.000'],
  ])('%d → %s', (amount, expected) => {
    expect(formatRupiah(amount)).toBe(expected.replace(' ', NBSP));
  });

  it('menandai arah uang di riwayat', () => {
    expect(formatSigned(40_000)).toBe(`+Rp${NBSP}40.000`);
    expect(formatSigned(-60_000)).toBe(`−Rp${NBSP}60.000`);
  });
});

describe('parseRupiah', () => {
  it.each([
    ['150000', 150_000],
    ['150.000', 150_000],
    ['Rp150.000', 150_000],
    ['Rp 1.500.000', 1_500_000],
    ['  rp. 25.000 ', 25_000],
    ['7', 7],
  ])('menerima %j', (input, expected) => {
    expect(parseRupiah(input)).toBe(expected);
  });

  // Koma ditolak: "10,5" bisa berarti sepuluh setengah atau salah ketik "10.500".
  it.each(['', 'abc', '10,5', '150.000,00', '1.50.000', '15.0000', '-5000', '1e6', '9999999999999999'])(
    'menolak %j',
    (input) => {
      expect(parseRupiah(input)).toBeNull();
    },
  );
});
