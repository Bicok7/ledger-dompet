import { useQuery } from '@tanstack/react-query';
import { CirclePlus, Send } from 'lucide-react';
import { Link } from 'react-router';
import { Alert, ErrorAlert, Loading, TxList } from '../components/ui';
import type { Summary } from '../lib/api';
import { formatDateTime } from '../lib/dates';
import { formatRupiah } from '../lib/rupiah';
import { useSignedIn } from '../lib/session';

export function Home() {
  const { user, api } = useSignedIn();
  const summary = useQuery({ queryKey: ['summary'], queryFn: () => api.get<Summary>('/api/v1/summary') });
  const firstName = user.name.split(' ')[0];

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1>Halo, {firstName}</h1>
          <p>Ringkasan dompetmu bulan ini.</p>
        </div>
      </div>

      {summary.isPending && <Loading />}
      {summary.isError && <ErrorAlert error={summary.error} />}
      {summary.data && (
        <div className="stack">
          <section className="hero" aria-labelledby="saldo-judul">
            <div>
              <h2 id="saldo-judul" className="hero-label">
                Saldo
              </h2>
              <p className="hero-amount">{formatRupiah(summary.data.balance)}</p>
              {summary.data.max_balance !== null && (
                <p className="hero-note">Batas saldo {formatRupiah(summary.data.max_balance)}</p>
              )}
            </div>
            <div className="btn-row">
              <Link className="btn" to="/topup">
                <CirclePlus size={20} strokeWidth={1.9} aria-hidden="true" />
                Top up
              </Link>
              <Link className="btn" to="/transfer">
                <Send size={20} strokeWidth={1.9} aria-hidden="true" />
                Transfer
              </Link>
            </div>
          </section>

          {summary.data.pending_topups.map((topup) => (
            <Alert
              key={topup.order_id}
              tone="warning"
              title={`Top up ${formatRupiah(topup.amount)} belum dikonfirmasi gateway`}
            >
              <p>
                Dibuat {formatDateTime(topup.created_at)}. <Link to={`/topup/${topup.order_id}`}>Lihat status</Link>
              </p>
            </Alert>
          ))}

          <dl className="stats">
            <div className="stat">
              <dt>Masuk bulan ini</dt>
              <dd className="in">{formatRupiah(summary.data.this_month.incoming)}</dd>
            </div>
            <div className="stat">
              <dt>Keluar bulan ini</dt>
              <dd>{formatRupiah(summary.data.this_month.outgoing)}</dd>
            </div>
            <div className="stat">
              <dt>Jumlah transaksi</dt>
              <dd>{summary.data.this_month.count}</dd>
            </div>
          </dl>

          <section className="card" aria-labelledby="terakhir">
            <div className="card-head">
              <h2 id="terakhir">Transaksi terakhir</h2>
              <Link to="/riwayat">Lihat semua</Link>
            </div>
            {summary.data.recent.length === 0 ? (
              <p className="empty">Belum ada transaksi. Mulai dengan top up saldo.</p>
            ) : (
              <TxList items={summary.data.recent} />
            )}
          </section>
        </div>
      )}
    </div>
  );
}
