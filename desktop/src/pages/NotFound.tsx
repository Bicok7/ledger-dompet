import { Link } from 'react-router';
import { PageHead } from '../components/ui';

export function NotFound({ home }: { home: string }) {
  return (
    <div className="page page-narrow">
      <PageHead title="Layar tidak ditemukan" description="Menu ini tidak ada, atau tidak tersedia untuk akunmu." />
      <Link className="btn" to={home}>
        Kembali ke awal
      </Link>
    </div>
  );
}
