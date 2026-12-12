// Semua waktu ditampilkan dalam WIB, sama dengan zona yang dipakai server untuk rekonsiliasi harian.
const ZONE = 'Asia/Jakarta';

const dateTime = new Intl.DateTimeFormat('id-ID', {
  timeZone: ZONE,
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});

const longDate = new Intl.DateTimeFormat('id-ID', {
  timeZone: 'UTC',
  weekday: 'long',
  day: 'numeric',
  month: 'long',
  year: 'numeric',
});

/** "2026-11-30T07:05:00Z" → "30 Nov 2026, 14.05" */
export function formatDateTime(iso: string | null | undefined): string {
  return iso ? dateTime.format(new Date(iso)) : '';
}

/** Tanggal kalender tanpa jam, seperti tanggal bisnis rekonsiliasi: "2026-11-29" → "Minggu, 29 November 2026". */
export function formatBusinessDate(day: string): string {
  return longDate.format(new Date(`${day}T00:00:00Z`));
}

/** Tanggal hari ini di WIB dalam format yyyy-mm-dd, untuk nilai awal input tanggal. */
export function todayInJakarta(offsetDays = 0): string {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone: ZONE }).format(new Date());
  const date = new Date(`${parts}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + offsetDays);
  return date.toISOString().slice(0, 10);
}
