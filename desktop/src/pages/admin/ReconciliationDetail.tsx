import { useQuery } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import { Link, useParams } from 'react-router';
import { Alert, Badge, ErrorAlert, Loading, PageHead } from '../../components/ui';
import type { ReconciliationItem, ReconciliationRun } from '../../lib/api';
import { formatBusinessDate, formatDateTime } from '../../lib/dates';
import { formatRupiah } from '../../lib/rupiah';
import { useSignedIn } from '../../lib/session';
import { RunBadge, TRIGGER_LABEL } from './Reconciliations';

const KIND_LABEL: Record<ReconciliationItem['kind'], string> = {
  TIDAK_ADA_DI_BUKU: 'Ada di gateway, belum di buku',
  TIDAK_ADA_DI_GATEWAY: 'Ada di buku, tidak ada di gateway',
  NOMINAL_BEDA: 'Nominal berbeda',
};

export function ReconciliationDetail() {
  const { id = '' } = useParams();
  const { api } = useSignedIn();
  const detail = useQuery({
    queryKey: ['admin', 'run', id],
    queryFn: () =>
      api.get<{ run: ReconciliationRun; items: ReconciliationItem[] }>(
        `/api/v1/admin/reconciliations/${encodeURIComponent(id)}`,
      ),
  });
  const run = detail.data?.run;

  return (
    <div className="page">
      <Link className="back-link" to="/admin/rekonsiliasi">
        <ArrowLeft size={18} strokeWidth={1.9} aria-hidden="true" />
        Rekonsiliasi
      </Link>
      <PageHead
        title={run ? formatBusinessDate(run.business_date) : 'Rekonsiliasi'}
        description="Hasil pencocokan untuk tanggal transaksi ini."
      />

      {detail.isPending && <Loading />}
      {detail.isError && <ErrorAlert error={detail.error} />}
      {run && detail.data && (
        <div className="stack">
          {!run.invariants_ok && (
            <Alert tone="error" title="Pemeriksaan invarian gagal">
              <p>{run.invariant_notes}</p>
            </Alert>
          )}

          <dl className="stats">
            <div className="stat">
              <dt>Cocok</dt>
              <dd>{run.matched}</dd>
            </div>
            <div className="stat">
              <dt>Dibukukan otomatis</dt>
              <dd>{run.auto_fixed}</dd>
            </div>
            <div className="stat">
              <dt>Perlu dicek</dt>
              <dd>{run.needs_review}</dd>
            </div>
          </dl>

          <section className="card" aria-labelledby="selisih">
            <div className="card-head">
              <div>
                <h2 id="selisih">Selisih</h2>
                <p>
                  Dijalankan {formatDateTime(run.started_at)} (
                  {(TRIGGER_LABEL[run.trigger] ?? run.trigger).toLowerCase()}).
                </p>
              </div>
              <RunBadge run={run} />
            </div>
            {detail.data.items.length === 0 ? (
              <p className="empty">Tidak ada selisih. Semua top up di buku cocok dengan laporan gateway.</p>
            ) : (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th scope="col">Nomor pesanan</th>
                      <th scope="col">Jenis selisih</th>
                      <th scope="col" className="num">
                        Gateway
                      </th>
                      <th scope="col" className="num">
                        Buku
                      </th>
                      <th scope="col">Tindakan</th>
                    </tr>
                  </thead>
                  <tbody>
                    {detail.data.items.map((item) => (
                      <tr key={item.order_id}>
                        <td className="mono">{item.order_id}</td>
                        <td>{KIND_LABEL[item.kind]}</td>
                        <td className="num">
                          {item.gateway_amount === null ? '–' : formatRupiah(item.gateway_amount)}
                        </td>
                        <td className="num">{item.ledger_amount === null ? '–' : formatRupiah(item.ledger_amount)}</td>
                        <td>
                          {item.auto_fixed ? (
                            <Badge tone="success">Dibukukan otomatis</Badge>
                          ) : (
                            <Badge tone="warning">Perlu dicek</Badge>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  );
}
