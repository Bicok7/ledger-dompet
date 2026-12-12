import { useQuery } from '@tanstack/react-query';
import { Badge, ErrorAlert, Loading, PageHead } from '../../components/ui';
import type { WebhookEvent } from '../../lib/api';
import { formatDateTime } from '../../lib/dates';
import { useSignedIn } from '../../lib/session';

const OUTCOME_LABEL: Record<string, string> = {
  DIBUKUKAN: 'Dibukukan',
  SUDAH_DIBUKUKAN: 'Sudah dibukukan, diabaikan',
  ORDER_TIDAK_DIKENAL: 'Pesanan tidak dikenal',
  NOMINAL_BEDA: 'Nominal berbeda, perlu dicek',
  DITANDAI_GAGAL: 'Top up ditandai gagal',
  TANDA_TANGAN_SALAH: 'Ditolak: tanda tangan salah',
  JSON_TIDAK_VALID: 'Ditolak: bukan JSON',
  DATA_TIDAK_LENGKAP: 'Ditolak: data tidak lengkap',
};

function outcomeLabel(outcome: string): string {
  if (outcome.startsWith('DIABAIKAN_')) return `Diabaikan (status ${outcome.slice('DIABAIKAN_'.length)})`;
  return OUTCOME_LABEL[outcome] ?? outcome;
}

export function Webhooks() {
  const { api } = useSignedIn();
  const events = useQuery({
    queryKey: ['admin', 'webhooks'],
    queryFn: () => api.get<WebhookEvent[]>('/api/v1/admin/webhooks'),
    refetchInterval: 10_000,
  });

  return (
    <div className="page">
      <PageHead
        title="Log webhook"
        description="50 notifikasi terakhir dari payment gateway. Notifikasi dobel tercatat di sini tapi hanya dibukukan sekali."
      />

      <section className="card" aria-labelledby="notifikasi">
        <h2 id="notifikasi" className="visually-hidden">
          Notifikasi
        </h2>
        {events.isPending && <Loading />}
        {events.isError && <ErrorAlert error={events.error} />}
        {events.data?.length === 0 && <p className="empty">Belum ada notifikasi masuk.</p>}
        {events.data && events.data.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th scope="col">Diterima</th>
                  <th scope="col">Nomor pesanan</th>
                  <th scope="col">Tanda tangan</th>
                  <th scope="col">Hasil</th>
                </tr>
              </thead>
              <tbody>
                {events.data.map((e) => (
                  <tr key={e.id}>
                    <td>{formatDateTime(e.received_at)}</td>
                    <td className="mono">{e.order_id ?? '–'}</td>
                    <td>
                      {e.signature_valid ? (
                        <Badge tone="success">Valid</Badge>
                      ) : (
                        <Badge tone="error">Tidak valid</Badge>
                      )}
                    </td>
                    <td>{outcomeLabel(e.outcome)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
