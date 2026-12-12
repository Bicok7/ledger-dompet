import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState, type ChangeEvent, type FormEvent } from 'react';
import { useNavigate } from 'react-router';
import { Alert, ErrorAlert, PageHead } from '../components/ui';
import { ApiError, type Meta, type Receipt, type Recipient, type Summary } from '../lib/api';
import { formatRupiah, parseRupiah } from '../lib/rupiah';
import { useSignedIn } from '../lib/session';

type Draft = { email: string; amount: string; note: string };
type Confirmation = { recipient: Recipient; amount: number; note: string; idempotencyKey: string };
type FieldErrors = Partial<Record<keyof Draft, string>>;

const NOTE_MAX = 100;

/**
 * Transfer dua langkah: isi form, lalu konfirmasi. Idempotency key dibuat saat layar konfirmasi muncul
 * dan dipakai ulang untuk setiap percobaan kirim, jadi klik ganda atau kirim ulang setelah koneksi putus
 * tetap menghasilkan satu transfer.
 */
export function Transfer() {
  const { api } = useSignedIn();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<Draft>({ email: '', amount: '', note: '' });
  const [errors, setErrors] = useState<FieldErrors>({});
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null);
  const [rejection, setRejection] = useState<string | null>(null);

  const meta = useQuery({ queryKey: ['meta'], queryFn: () => api.get<Meta>('/api/v1/meta'), staleTime: Infinity });
  const summary = useQuery({ queryKey: ['summary'], queryFn: () => api.get<Summary>('/api/v1/summary') });
  const balance = summary.data?.balance;
  const limits = meta.data?.limits;

  const check = useMutation({
    mutationFn: (email: string) => api.get<Recipient>(`/api/v1/recipients?email=${encodeURIComponent(email)}`),
  });

  const send = useMutation({
    mutationFn: (c: Confirmation) =>
      api.postWithHeaders<Receipt>(
        '/api/v1/transfers',
        { recipient_email: c.recipient.email, amount: c.amount, note: c.note },
        { headers: { 'Idempotency-Key': c.idempotencyKey } },
      ),
    onSuccess: async ({ data }) => {
      await queryClient.invalidateQueries({ queryKey: ['summary'] });
      await queryClient.invalidateQueries({ queryKey: ['transactions'] });
      navigate(`/riwayat/${data.id}`, { state: { justSent: true } });
    },
    onError: (error) => {
      // Penolakan dari server (saldo kurang, penerima tidak aktif) final: kembali ke form.
      // Error jaringan tidak final: tetap di layar konfirmasi dan boleh dicoba lagi dengan key yang sama.
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
        setConfirmation(null);
        setRejection(error.message);
      }
    },
  });

  const validate = (): { amount: number; errors: FieldErrors } => {
    const found: FieldErrors = {};
    const amount = parseRupiah(draft.amount);
    if (draft.email.trim() === '') found.email = 'Isi email penerima.';
    if (amount === null) {
      found.amount = 'Tulis nominal dengan angka saja, misalnya 150000 atau 150.000.';
    } else if (limits && (amount < limits.transfer_min || amount > limits.transfer_max)) {
      found.amount = `Nominal harus antara ${formatRupiah(limits.transfer_min)} dan ${formatRupiah(limits.transfer_max)}.`;
    } else if (balance !== undefined && amount > balance) {
      found.amount = `Saldo tidak cukup. Saldo sekarang ${formatRupiah(balance)}.`;
    }
    if (draft.note.trim().length > NOTE_MAX) found.note = `Catatan maksimal ${NOTE_MAX} karakter.`;
    return { amount: amount ?? 0, errors: found };
  };

  const proceed = async (event: FormEvent) => {
    event.preventDefault();
    setRejection(null);
    const result = validate();
    setErrors(result.errors);
    if (Object.keys(result.errors).length > 0) return;
    try {
      const recipient = await check.mutateAsync(draft.email.trim());
      send.reset();
      setConfirmation({
        recipient,
        amount: result.amount,
        note: draft.note.trim(),
        idempotencyKey: crypto.randomUUID(),
      });
    } catch (e) {
      if (e instanceof ApiError && e.status !== 0) setErrors({ email: e.message });
    }
  };

  if (confirmation) {
    const networkFailed = send.error instanceof ApiError && send.error.status === 0;
    return (
      <div className="page page-narrow">
        <PageHead
          title="Konfirmasi transfer"
          description="Periksa lagi sebelum mengirim. Transfer tidak bisa dibatalkan."
        />
        <div className="stack">
          {networkFailed && (
            <Alert tone="warning" title="Koneksi terputus saat mengirim" live>
              <p>
                Belum pasti transfer ini sampai di server. Kirim lagi aman: permintaan memakai kunci yang sama, jadi
                server tidak akan mencatatnya dua kali.
              </p>
            </Alert>
          )}
          {send.isError && !networkFailed && !(send.error instanceof ApiError && send.error.status < 500) && (
            <ErrorAlert error={send.error} title="Transfer belum terkirim" />
          )}
          <section className="card" aria-labelledby="ringkasan-transfer">
            <h2 id="ringkasan-transfer" className="visually-hidden">
              Ringkasan transfer
            </h2>
            <p className="amount-big">{formatRupiah(confirmation.amount)}</p>
            <dl className="facts">
              <dt>Penerima</dt>
              <dd>
                {confirmation.recipient.name}
                <br />
                <span className="muted">{confirmation.recipient.email}</span>
              </dd>
              <dt>Catatan</dt>
              <dd>{confirmation.note || <span className="muted">Tanpa catatan</span>}</dd>
              {balance !== undefined && (
                <>
                  <dt>Saldo setelah transfer</dt>
                  <dd className="money">{formatRupiah(balance - confirmation.amount)}</dd>
                </>
              )}
            </dl>
          </section>
          <div className="btn-row">
            <button type="button" className="btn" onClick={() => send.mutate(confirmation)} disabled={send.isPending}>
              {send.isPending
                ? 'Mengirim…'
                : networkFailed
                  ? 'Kirim lagi'
                  : `Kirim ${formatRupiah(confirmation.amount)}`}
            </button>
            <button
              type="button"
              className="btn btn-quiet"
              onClick={() => setConfirmation(null)}
              disabled={send.isPending}
            >
              Ubah
            </button>
          </div>
        </div>
      </div>
    );
  }

  const fieldProps = (key: keyof Draft, hint?: boolean) => ({
    id: key,
    value: draft[key],
    onChange: (e: ChangeEvent<HTMLInputElement>) => setDraft({ ...draft, [key]: e.target.value }),
    'aria-invalid': errors[key] ? true : undefined,
    'aria-describedby':
      [hint ? `${key}-hint` : null, errors[key] ? `${key}-error` : null].filter(Boolean).join(' ') || undefined,
  });

  return (
    <div className="page page-narrow">
      <PageHead
        title="Transfer"
        description={
          balance !== undefined
            ? `Saldo tersedia ${formatRupiah(balance)}.`
            : 'Kirim saldo ke pengguna Ledger Dompet lain.'
        }
      />
      <div className="stack">
        {rejection && (
          <Alert tone="error" title="Transfer ditolak" live>
            <p>{rejection}</p>
          </Alert>
        )}
        {check.isError && !(check.error instanceof ApiError && check.error.status !== 0) && (
          <ErrorAlert error={check.error} title="Penerima belum bisa diperiksa" />
        )}
        <form className="card form" onSubmit={proceed} noValidate>
          <div className="field">
            <label htmlFor="email">Email penerima</label>
            <input type="email" autoComplete="off" {...fieldProps('email')} />
            {errors.email && (
              <p id="email-error" className="error-text">
                {errors.email}
              </p>
            )}
          </div>
          <div className="field">
            <label htmlFor="amount">Nominal</label>
            <div className="input-prefix">
              <span aria-hidden="true">Rp</span>
              <input type="text" inputMode="numeric" autoComplete="off" {...fieldProps('amount', true)} />
            </div>
            <p id="amount-hint" className="hint">
              {limits
                ? `Minimal ${formatRupiah(limits.transfer_min)}, maksimal ${formatRupiah(limits.transfer_max)}.`
                : 'Tulis nominal dalam rupiah.'}
            </p>
            {errors.amount && (
              <p id="amount-error" className="error-text">
                {errors.amount}
              </p>
            )}
          </div>
          <div className="field">
            <label htmlFor="note">Catatan (opsional)</label>
            <input type="text" maxLength={NOTE_MAX + 20} {...fieldProps('note', true)} />
            <p id="note-hint" className="hint">
              Terlihat oleh penerima. Maksimal {NOTE_MAX} karakter.
            </p>
            {errors.note && (
              <p id="note-error" className="error-text">
                {errors.note}
              </p>
            )}
          </div>
          <button className="btn btn-block" type="submit" disabled={check.isPending}>
            {check.isPending ? 'Memeriksa penerima…' : 'Lanjut'}
          </button>
        </form>
      </div>
    </div>
  );
}
