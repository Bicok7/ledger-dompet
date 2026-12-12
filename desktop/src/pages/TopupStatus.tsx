import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import { useEffect } from 'react';
import { Link, useParams } from 'react-router';
import { Alert, ErrorAlert, Loading, PageHead, SETTLED_VIA_LABEL, TopupBadge } from '../components/ui';
import type { Topup } from '../lib/api';
import { formatDateTime } from '../lib/dates';
import { closePaymentWindow, openPaymentWindow, paymentUrlFor } from '../lib/platform';
import { formatRupiah } from '../lib/rupiah';
import { useSignedIn } from '../lib/session';

// Selama menunggu, status ditanya ulang ke server API (bukan ke gateway) setiap 2 detik.
const POLL_MS = 2_000;

export function TopupStatus() {
  const { orderId = '' } = useParams();
  const { api } = useSignedIn();
  const queryClient = useQueryClient();

  const topup = useQuery({
    queryKey: ['topup', orderId],
    queryFn: () => api.get<Topup>(`/api/v1/topups/${encodeURIComponent(orderId)}`),
    refetchInterval: (query) => (query.state.data?.status === 'pending' ? POLL_MS : false),
  });

  const check = useMutation({
    mutationFn: () => api.post<Topup>(`/api/v1/topups/${encodeURIComponent(orderId)}/check`),
    onSuccess: (updated) => queryClient.setQueryData(['topup', orderId], updated),
  });

  const status = topup.data?.status;
  useEffect(() => {
    if (status === 'paid' || status === 'failed') {
      closePaymentWindow(orderId);
      // refetchType 'all': Beranda dan Riwayat sedang tidak tampil, jadi tanpa ini datanya baru diambil ulang
      // saat dibuka, dan saldo lama sempat terlihat sesaat padahal top up sudah masuk.
      for (const queryKey of [['summary'], ['topups'], ['transactions']]) {
        void queryClient.invalidateQueries({ queryKey, refetchType: 'all' });
      }
    }
  }, [status, orderId, queryClient]);

  const canReopen = status === 'pending' && paymentUrlFor(orderId) !== undefined;

  return (
    <div className="page page-narrow">
      <Link className="back-link" to="/topup">
        <ArrowLeft size={18} strokeWidth={1.9} aria-hidden="true" />
        Top up
      </Link>
      <PageHead title="Status top up" />

      {topup.isPending && <Loading />}
      {topup.isError && <ErrorAlert error={topup.error} />}
      {topup.data && (
        <div className="stack">
          {topup.data.status === 'paid' && (
            <Alert tone="success" title={`Saldo bertambah ${formatRupiah(topup.data.amount)}`} live>
              <p>Dibukukan lewat {topup.data.settled_via ? SETTLED_VIA_LABEL[topup.data.settled_via] : 'gateway'}.</p>
            </Alert>
          )}
          {topup.data.status === 'failed' && (
            <Alert tone="error" title="Top up tidak jadi" live>
              <p>Tagihan dibatalkan atau tidak bisa dibuat. Saldo tidak berubah.</p>
            </Alert>
          )}
          {topup.data.status === 'pending' && (
            <Alert tone="info" title="Menunggu konfirmasi dari payment gateway">
              <p>
                Selesaikan pembayaran di jendela gateway. Halaman ini diperbarui sendiri. Kalau sudah bayar tapi status
                belum berubah, notifikasinya mungkin tertunda; tanyakan langsung ke gateway.
              </p>
              <div className="btn-row">
                <button type="button" className="btn" onClick={() => check.mutate()} disabled={check.isPending}>
                  {check.isPending ? 'Menanyakan…' : 'Cek status ke gateway'}
                </button>
                {canReopen && (
                  <button type="button" className="btn btn-secondary" onClick={() => void openPaymentWindow(orderId)}>
                    Buka halaman pembayaran
                  </button>
                )}
              </div>
            </Alert>
          )}
          {check.isSuccess && check.data.status === 'pending' && (
            <Alert tone="warning" title="Gateway belum menerima pembayaran" live>
              <p>Kalau sudah membayar, tunggu sebentar lalu cek lagi.</p>
            </Alert>
          )}
          {check.isError && <ErrorAlert error={check.error} title="Status belum bisa dicek" />}

          <section className="card" aria-labelledby="rincian">
            <div className="card-head">
              <h2 id="rincian">Rincian</h2>
              <TopupBadge status={topup.data.status} />
            </div>
            <p className="amount-big">{formatRupiah(topup.data.amount)}</p>
            <dl className="facts">
              <dt>Nomor pesanan</dt>
              <dd className="mono">{topup.data.order_id}</dd>
              <dt>Dibuat</dt>
              <dd>{formatDateTime(topup.data.created_at)}</dd>
              {topup.data.settled_at && (
                <>
                  <dt>Lunas</dt>
                  <dd>{formatDateTime(topup.data.settled_at)}</dd>
                </>
              )}
              {topup.data.transaction_id && (
                <>
                  <dt>Transaksi</dt>
                  <dd>
                    <Link to={`/riwayat/${topup.data.transaction_id}`}>Lihat jurnal</Link>
                  </dd>
                </>
              )}
            </dl>
          </section>
        </div>
      )}
    </div>
  );
}
