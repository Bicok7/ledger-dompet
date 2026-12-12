import {
  ArrowDownLeft,
  ArrowUpRight,
  CircleAlert,
  CircleCheck,
  Info,
  Moon,
  Sun,
  TriangleAlert,
  type LucideIcon,
} from 'lucide-react';
import type { ReactNode } from 'react';
import {
  Button,
  SelectionIndicator,
  ToggleButton,
  ToggleButtonGroup,
  Tooltip,
  TooltipTrigger,
} from 'react-aria-components';
import { Link } from 'react-router';
import { ApiError, type Topup, type Transaction } from '../lib/api';
import { formatDateTime } from '../lib/dates';
import { formatRupiah, formatSigned } from '../lib/rupiah';
import { useTheme } from '../lib/theme';

type Tone = 'info' | 'success' | 'warning' | 'error';

const ALERT_ICON: Record<Tone, LucideIcon> = {
  info: Info,
  success: CircleCheck,
  warning: TriangleAlert,
  error: CircleAlert,
};

export function Alert({
  tone,
  title,
  children,
  live,
}: {
  tone: Tone;
  title?: string;
  children?: ReactNode;
  /** Diumumkan pembaca layar saat muncul. Error memakai "alert", sisanya "status". */
  live?: boolean;
}) {
  const Icon = ALERT_ICON[tone];
  const role = live ? (tone === 'error' ? 'alert' : 'status') : undefined;
  return (
    <div className={`alert alert-${tone}`} role={role}>
      <span className="alert-icon" aria-hidden="true">
        <Icon size={20} strokeWidth={1.9} />
      </span>
      <div>
        {title && <strong>{title}</strong>}
        {children}
      </div>
    </div>
  );
}

/** Pesan untuk error dari useQuery/useMutation. */
export function ErrorAlert({ error, title = 'Data tidak bisa dimuat' }: { error: unknown; title?: string }) {
  const message = error instanceof ApiError ? error.message : 'Terjadi kesalahan yang tidak terduga.';
  return (
    <Alert tone="error" title={title} live>
      <p>{message}</p>
    </Alert>
  );
}

export function Loading({ label = 'Memuat…' }: { label?: string }) {
  return (
    <p className="loading" role="status">
      {label}
    </p>
  );
}

export function PageHead({
  title,
  description,
  children,
}: {
  title: string;
  description?: ReactNode;
  children?: ReactNode;
}) {
  return (
    <div className="page-head">
      <div>
        <h1>{title}</h1>
        {description && <p>{description}</p>}
      </div>
      {children}
    </div>
  );
}

export function Badge({ tone, children }: { tone: 'success' | 'warning' | 'error' | 'neutral'; children: ReactNode }) {
  return <span className={`badge badge-${tone}`}>{children}</span>;
}

export function TopupBadge({ status }: { status: Topup['status'] }) {
  if (status === 'paid') return <Badge tone="success">Berhasil</Badge>;
  if (status === 'failed') return <Badge tone="error">Gagal</Badge>;
  return <Badge tone="warning">Menunggu pembayaran</Badge>;
}

export const SETTLED_VIA_LABEL: Record<NonNullable<Topup['settled_via']>, string> = {
  webhook: 'notifikasi gateway',
  status_check: 'cek status manual',
  reconciliation: 'rekonsiliasi harian',
};

export function TxList({ items }: { items: Transaction[] }) {
  return (
    <ul className="tx-list">
      {items.map((tx) => {
        const incoming = tx.amount > 0;
        const Icon = incoming ? ArrowDownLeft : ArrowUpRight;
        const title = tx.type === 'topup' ? 'Top up' : incoming ? `Dari ${tx.counterparty}` : `Ke ${tx.counterparty}`;
        return (
          <li key={`${tx.id}-${tx.amount}`}>
            <Link className="tx" to={`/riwayat/${tx.id}`}>
              <span className={incoming ? 'tx-icon in' : 'tx-icon'} aria-hidden="true">
                <Icon size={20} strokeWidth={1.9} />
              </span>
              <span className="tx-main">
                <strong>{title}</strong>
                <span>
                  {tx.type === 'transfer' && tx.description !== 'Transfer' ? `${tx.description} · ` : ''}
                  {formatDateTime(tx.occurred_at)}
                </span>
              </span>
              <span className="tx-amount">
                <span className={incoming ? 'money in' : 'money'}>{formatSigned(tx.amount)}</span>
                <small className="money">Saldo {formatRupiah(tx.balance_after)}</small>
              </span>
            </Link>
          </li>
        );
      })}
    </ul>
  );
}

export function ThemeToggle() {
  const [theme, toggle] = useTheme();
  const Icon = theme === 'dark' ? Sun : Moon;
  const label = theme === 'dark' ? 'Pakai tema terang' : 'Pakai tema gelap';
  return (
    <TooltipTrigger delay={400}>
      <Button className="icon-btn" onPress={toggle} aria-label={label}>
        <Icon size={20} strokeWidth={1.9} aria-hidden="true" />
      </Button>
      <Tooltip className="tooltip" offset={8}>
        {label}
      </Tooltip>
    </TooltipTrigger>
  );
}

/** Dua batang sama panjang: debit dan kredit yang selalu seimbang. */
export function BrandMark() {
  return (
    <svg className="brand-mark" width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">
      <rect x="2" y="5" width="20" height="5" rx="1" fill="currentColor" />
      <rect x="2" y="14" width="20" height="5" rx="1" fill="currentColor" opacity="0.55" />
    </svg>
  );
}

/**
 * Segmented control untuk pilihan pendek yang saling eksklusif. Dibangun dari ToggleButtonGroup
 * React Aria (dibacakan sebagai grup radio); penanda pilihan bergeser ke tombol yang baru dipilih.
 */
export function Segmented<T extends string>({
  label,
  options,
  value,
  onChange,
}: {
  label: string;
  options: readonly { value: T; label: string }[];
  value: T;
  onChange: (value: T) => void;
}) {
  return (
    <ToggleButtonGroup
      className="segmented"
      aria-label={label}
      selectionMode="single"
      disallowEmptySelection
      selectedKeys={[value]}
      onSelectionChange={(keys) => {
        const picked = options.find((o) => keys.has(o.value));
        if (picked) onChange(picked.value);
      }}
    >
      {options.map((o) => (
        <ToggleButton key={o.value} id={o.value} className="segment">
          <SelectionIndicator className="segment-indicator" />
          {o.label}
        </ToggleButton>
      ))}
    </ToggleButtonGroup>
  );
}
