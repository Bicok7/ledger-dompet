import { useInfiniteQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { ErrorAlert, Loading, PageHead, Segmented, TxList } from '../components/ui';
import type { TransactionPage } from '../lib/api';
import { useSignedIn } from '../lib/session';

const FILTERS = [
  { value: 'all', label: 'Semua' },
  { value: 'in', label: 'Masuk' },
  { value: 'out', label: 'Keluar' },
] as const;

type Direction = (typeof FILTERS)[number]['value'];

const PAGE_SIZE = 20;

export function History() {
  const { api } = useSignedIn();
  const [params, setParams] = useSearchParams();
  // Disimpan di state juga, bukan hanya di URL: perubahan URL berjalan sebagai transisi, dan selama itu
  // pilihan yang baru diklik sempat kembali ke pilihan lama.
  const [direction, setDirection] = useState<Direction>(() =>
    FILTERS.some((f) => f.value === params.get('arah')) ? (params.get('arah') as Direction) : 'all',
  );
  const choose = (value: Direction) => {
    setDirection(value);
    setParams(value === 'all' ? {} : { arah: value }, { replace: true });
  };

  const pages = useInfiniteQuery({
    queryKey: ['transactions', direction],
    queryFn: ({ pageParam }) =>
      api.get<TransactionPage>(
        `/api/v1/transactions?limit=${PAGE_SIZE}&direction=${direction}${pageParam === null ? '' : `&before=${pageParam}`}`,
      ),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.next_cursor,
  });

  const items = pages.data?.pages.flatMap((p) => p.data) ?? [];

  return (
    <div className="page">
      <PageHead title="Riwayat" description="Semua uang masuk dan keluar dari dompetmu, yang terbaru di atas." />

      <section className="card" aria-labelledby="daftar-transaksi">
        <div className="card-head">
          <h2 id="daftar-transaksi">Transaksi</h2>
          <Segmented label="Tampilkan" options={FILTERS} value={direction} onChange={choose} />
        </div>

        {pages.isPending && <Loading />}
        {pages.isError && <ErrorAlert error={pages.error} />}
        {pages.isSuccess && items.length === 0 && <p className="empty">Tidak ada transaksi untuk filter ini.</p>}
        {items.length > 0 && <TxList items={items} />}
        {pages.hasNextPage && (
          <div className="btn-row list-more">
            <button
              type="button"
              className="btn btn-secondary"
              onClick={() => void pages.fetchNextPage()}
              disabled={pages.isFetchingNextPage}
            >
              {pages.isFetchingNextPage ? 'Memuat…' : 'Muat lebih banyak'}
            </button>
          </div>
        )}
      </section>
    </div>
  );
}
