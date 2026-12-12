import { useQuery } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import { Link, useLocation, useParams } from 'react-router';
import { Alert, Badge, ErrorAlert, Loading, PageHead } from '../components/ui';
import type { TransactionDetail as Detail } from '../lib/api';
import { formatDateTime } from '../lib/dates';
import { formatRupiah, formatSigned } from '../lib/rupiah';
import { useSignedIn } from '../lib/session';

/** Detail satu transaksi, termasuk baris jurnal double-entry-nya. */
export function TransactionDetail() {
  const { id = '' } = useParams();
  const { api, user } = useSignedIn();
  const location = useLocation();
  const justSent = (location.state as { justSent?: boolean } | null)?.justSent === true;

  const detail = useQuery({
    queryKey: ['transaction', id],
    queryFn: () => api.get<Detail>(`/api/v1/transactions/${encodeURIComponent(id)}`),
  });

  const d = detail.data;
  const isAdmin = user.role === 'admin';
  const title = !d
    ? 'Transaksi'
    : d.type === 'topup'
      ? 'Top up'
      : d.amount < 0 || isAdmin
        ? 'Transfer keluar'
        : 'Transfer masuk';

  return (
    <div className="page page-narrow">
      <Link className="back-link" to={isAdmin ? '/admin/buku-besar' : '/riwayat'}>
        <ArrowLeft size={18} strokeWidth={1.9} aria-hidden="true" />
        {isAdmin ? 'Buku besar' : 'Riwayat'}
      </Link>
      <PageHead title={isAdmin && d?.type === 'transfer' ? 'Transfer' : title} />

      {detail.isPending && <Loading />}
      {detail.isError && <ErrorAlert error={detail.error} title="Transaksi tidak bisa dibuka" />}
      {d && (
        <div className="stack">
          {justSent && <Alert tone="success" title="Transfer terkirim" live />}

          <section className="card" aria-labelledby="ringkasan">
            <h2 id="ringkasan" className="visually-hidden">
              Ringkasan
            </h2>
            <p className={d.amount > 0 && !isAdmin ? 'amount-big in' : 'amount-big'}>
              {isAdmin ? formatRupiah(d.amount) : formatSigned(d.amount)}
            </p>
            <dl className="facts">
              <dt>{d.type === 'topup' ? 'Sumber' : d.amount < 0 ? 'Penerima' : 'Pengirim'}</dt>
              <dd>{d.counterparty}</dd>
              <dt>Waktu</dt>
              <dd>{formatDateTime(d.occurred_at)}</dd>
              {d.type === 'transfer' && (
                <>
                  <dt>Catatan</dt>
                  <dd>{d.description === 'Transfer' ? <span className="muted">Tanpa catatan</span> : d.description}</dd>
                </>
              )}
              {d.external_ref && (
                <>
                  <dt>Nomor pesanan</dt>
                  <dd className="mono">{d.external_ref}</dd>
                </>
              )}
              <dt>ID jurnal</dt>
              <dd className="mono">{d.id}</dd>
            </dl>
          </section>

          <section className="card" aria-labelledby="jurnal">
            <div className="card-head">
              <div>
                <h2 id="jurnal">Jurnal</h2>
                <p>Setiap transaksi dicatat di dua sisi. Jumlah debit dan kredit selalu sama.</p>
              </div>
              {d.total_debit === d.total_credit ? (
                <Badge tone="success">Seimbang</Badge>
              ) : (
                <Badge tone="error">Tidak seimbang</Badge>
              )}
            </div>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th scope="col">Akun</th>
                    <th scope="col" className="num">
                      Debit
                    </th>
                    <th scope="col" className="num">
                      Kredit
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {d.entries.map((e) => (
                    <tr key={`${e.account_code}-${e.side}`}>
                      <td>
                        {e.account_name}
                        <br />
                        <span className="muted mono">{e.account_code}</span>
                      </td>
                      <td className="num">{e.side === 'D' ? formatRupiah(e.amount) : ''}</td>
                      <td className="num">{e.side === 'K' ? formatRupiah(e.amount) : ''}</td>
                    </tr>
                  ))}
                </tbody>
                <tfoot>
                  <tr>
                    <th scope="row">Total</th>
                    <td className="num">{formatRupiah(d.total_debit)}</td>
                    <td className="num">{formatRupiah(d.total_credit)}</td>
                  </tr>
                </tfoot>
              </table>
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
