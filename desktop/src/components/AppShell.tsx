import {
  BookOpen,
  CirclePlus,
  History,
  House,
  KeyRound,
  LogOut,
  Scale,
  Send,
  Webhook,
  type LucideIcon,
} from 'lucide-react';
import { NavLink, Outlet } from 'react-router';
import { useSignedIn } from '../lib/session';
import { BrandMark, ThemeToggle } from './ui';

type Item = { to: string; label: string; icon: LucideIcon };

const WALLET: Item[] = [
  { to: '/beranda', label: 'Beranda', icon: House },
  { to: '/topup', label: 'Top up', icon: CirclePlus },
  { to: '/transfer', label: 'Transfer', icon: Send },
  { to: '/riwayat', label: 'Riwayat', icon: History },
  { to: '/token-api', label: 'Token API', icon: KeyRound },
];

const ADMIN: Item[] = [
  { to: '/admin/buku-besar', label: 'Buku besar', icon: BookOpen },
  { to: '/admin/rekonsiliasi', label: 'Rekonsiliasi', icon: Scale },
  { to: '/admin/webhook', label: 'Log webhook', icon: Webhook },
];

/** Kerangka layar setelah login: menu di sidebar kiri, isi di kanan. */
export function AppShell() {
  const { user, server, signOut } = useSignedIn();
  const isAdmin = user.role === 'admin';

  return (
    <div className="app">
      <a className="skip-link" href="#konten">
        Langsung ke isi
      </a>
      <aside className="sidebar">
        <div className="brand">
          <BrandMark />
          Ledger Dompet
        </div>

        <nav className="nav-group" aria-labelledby="menu-judul">
          <h2 id="menu-judul">{isAdmin ? 'Tim keuangan' : 'Dompet'}</h2>
          <ul>
            {(isAdmin ? ADMIN : WALLET).map(({ to, label, icon: Icon }) => (
              <li key={to}>
                <NavLink to={to}>
                  <Icon size={20} strokeWidth={1.9} aria-hidden="true" />
                  {label}
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>

        <div className="sidebar-foot">
          <div className="who">
            <strong>{user.name}</strong>
            <span>{user.email}</span>
            <span title="Alamat server API">{server.replace(/^https?:\/\//, '')}</span>
          </div>
          <div className="sidebar-actions">
            <button type="button" className="btn btn-quiet" onClick={() => void signOut()}>
              <LogOut size={18} strokeWidth={1.9} aria-hidden="true" />
              Keluar
            </button>
            <ThemeToggle />
          </div>
        </div>
      </aside>

      <main id="konten" className="content" tabIndex={-1}>
        <Outlet />
      </main>
    </div>
  );
}
