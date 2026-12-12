import { useQuery } from '@tanstack/react-query';
import { Alert, ErrorAlert, Loading, PageHead } from '../../components/ui';
import type { LedgerView } from '../../lib/api';
import { formatRupiah } from '../../lib/rupiah';
import { useSignedIn } from '../../lib/session';

export function AdminLedger() {
  const { api } = useSignedIn();
  const ledger = useQuery({
    queryKey: ['admin', 'ledger'],
    queryFn: () => api.get<LedgerView>('/api/v1/admin/ledger'),
  });
  const data = ledger.data;

  return (
    <div className="page">
      <PageHead
        title="Buku besar"
        description="Saldo semua akun dan hasil pemeriksaan invarian, dihitung saat layar dibuka."
      />

      {ledger.isPending && <Loading />}
      {ledger.isError && <ErrorAlert error={ledger.error} />}
      {data && (
        <div className="stack">
          {data.violations.length === 0 ? (
            <Alert tone="success" title="Semua pemeriksaan lolos">
              <p>
                Total debit sama dengan total kredit, setiap jurnal seimbang, saldo tersimpan cocok dengan hasil hitung
                ulang dari jurnal, dan total saldo dompet sama dengan kas di gateway.
              </p>
            </Alert>
          ) : (
            <Alert tone="error" title={`${data.violations.length} pemeriksaan gagal`}>
              <ul>
                {data.violations.map((v) => (
                  <li key={v}>{v}</li>
                ))}
              </ul>
            </Alert>
          )}

          <dl className="stats">
            <div className="stat">
              <dt>Total debit</dt>
              <dd>{formatRupiah(data.totals.debit)}</dd>
            </div>
            <div className="stat">
              <dt>Total kredit</dt>
              <dd>{formatRupiah(data.totals.credit)}</dd>
            </div>
            <div className="stat">
              <dt>Saldo semua dompet</dt>
              <dd>{formatRupiah(data.totals.wallet_sum)}</dd>
            </div>
            <div className="stat">
              <dt>Kas di gateway</dt>
              <dd>{formatRupiah(data.totals.gateway_cash)}</dd>
            </div>
          </dl>

          <section className="card" aria-labelledby="akun">
            <div className="card-head">
              <div>
                <h2 id="akun">Akun</h2>
                <p>Dompet pengguna adalah kewajiban: uang yang dititipkan pengguna ke platform.</p>
              </div>
            </div>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th scope="col">Kode</th>
                    <th scope="col">Nama</th>
                    <th scope="col">Jenis</th>
                    <th scope="col" className="num">
                      Saldo
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {data.accounts.map((a) => (
                    <tr key={a.code}>
                      <td className="mono">{a.code}</td>
                      <td>{a.name}</td>
                      <td>{a.type === 'asset' ? 'Aset' : 'Kewajiban'}</td>
                      <td className="num">{formatRupiah(a.balance)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
