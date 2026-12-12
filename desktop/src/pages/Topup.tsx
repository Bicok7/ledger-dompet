import { useMutation, useQuery } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { ErrorAlert, Loading, PageHead, TopupBadge } from '../components/ui';
import { ApiError, type Meta, type Topup as TopupView, type TopupStarted } from '../lib/api';
import { formatDateTime } from '../lib/dates';
import { openPaymentWindow, rememberPaymentUrl } from '../lib/platform';
import { formatRupiah, groupDigits, parseRupiah } from '../lib/rupiah';
import { useSignedIn } from '../lib/session';

export function Topup() {
  const { api } = useSignedIn();
  const navigate = useNavigate();
  const [input, setInput] = useState('');
  const [inputError, setInputError] = useState<string | null>(null);

  const meta = useQuery({ queryKey: ['meta'], queryFn: () => api.get<Meta>('/api/v1/meta'), staleTime: Infinity });
  const recent = useQuery({ queryKey: ['topups'], queryFn: () => api.get<TopupView[]>('/api/v1/topups') });

  const start = useMutation({
    mutationFn: (amount: number) => api.post<TopupStarted>('/api/v1/topups', { amount }),
    onSuccess: async (started) => {
      rememberPaymentUrl(started.order_id, started.payment_url);
      await openPaymentWindow(started.order_id);
      navigate(`/topup/${started.order_id}`);
    },
  });

  const limits = meta.data?.limits;

  const submit = (event: FormEvent) => {
    event.preventDefault();
    const amount = parseRupiah(input);
    if (amount === null) {
      setInputError('Tulis nominal dengan angka saja, misalnya 150000 atau 150.000.');
      return;
    }
    if (limits && (amount < limits.topup_min || amount > limits.topup_max)) {
      setInputError(
        `Nominal top up harus antara ${formatRupiah(limits.topup_min)} dan ${formatRupiah(limits.topup_max)}.`,
      );
      return;
    }
    setInputError(null);
    start.mutate(amount);
  };

  // Error validasi dari server (misalnya batas saldo) ditampilkan di bawah kotak nominal, sama seperti error lokal.
  const serverFieldError = start.error instanceof ApiError && start.error.status < 500 ? start.error.message : null;
  const error = inputError ?? serverFieldError;

  return (
    <div className="page">
      <PageHead
        title="Top up"
        description="Isi saldo lewat payment gateway. Saldo bertambah setelah pembayaran dikonfirmasi."
      />

      <div className="grid-2">
        <section className="card" aria-labelledby="isi-saldo">
          <div className="card-head">
            <h2 id="isi-saldo">Isi saldo</h2>
          </div>
          {start.isError && !serverFieldError && <ErrorAlert error={start.error} title="Top up belum bisa dibuat" />}
          <form className="form" onSubmit={submit} noValidate>
            <div className="field">
              <label htmlFor="nominal">Nominal</label>
              <div className="input-prefix">
                <span aria-hidden="true">Rp</span>
                <input
                  id="nominal"
                  type="text"
                  inputMode="numeric"
                  autoComplete="off"
                  value={input}
                  onChange={(e) => setInput(e.target.value)}
                  aria-invalid={error ? true : undefined}
                  aria-describedby={error ? 'nominal-hint nominal-error' : 'nominal-hint'}
                />
              </div>
              <p id="nominal-hint" className="hint">
                {limits
                  ? `Minimal ${formatRupiah(limits.topup_min)}, maksimal ${formatRupiah(limits.topup_max)} per top up.`
                  : 'Tulis nominal dalam rupiah.'}
              </p>
              {error && (
                <p id="nominal-error" className="error-text">
                  {error}
                </p>
              )}
            </div>
            {meta.data && (
              <div className="chips" role="group" aria-label="Nominal cepat">
                {meta.data.quick_topup_amounts.map((amount) => (
                  <button key={amount} type="button" className="chip" onClick={() => setInput(groupDigits(amount))}>
                    {formatRupiah(amount)}
                  </button>
                ))}
              </div>
            )}
            <button className="btn btn-block" type="submit" disabled={start.isPending}>
              {start.isPending ? 'Membuat tagihan…' : 'Lanjut ke pembayaran'}
            </button>
          </form>
        </section>

        <section className="card" aria-labelledby="top-up-terakhir">
          <div className="card-head">
            <h2 id="top-up-terakhir">Top up terakhir</h2>
          </div>
          {recent.isPending && <Loading />}
          {recent.isError && <ErrorAlert error={recent.error} />}
          {recent.data?.length === 0 && <p className="empty">Belum pernah top up.</p>}
          {recent.data && recent.data.length > 0 && (
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th scope="col">Waktu</th>
                    <th scope="col" className="num">
                      Nominal
                    </th>
                    <th scope="col">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {recent.data.map((t) => (
                    <tr key={t.order_id}>
                      <td>
                        <Link to={`/topup/${t.order_id}`}>{formatDateTime(t.created_at)}</Link>
                      </td>
                      <td className="num">{formatRupiah(t.amount)}</td>
                      <td>
                        <TopupBadge status={t.status} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
