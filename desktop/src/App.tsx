import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { HashRouter, Navigate, Route, Routes } from 'react-router';
import { AppShell } from './components/AppShell';
import { ApiError } from './lib/api';
import { SessionProvider, useSession } from './lib/session';
import { AdminLedger } from './pages/admin/AdminLedger';
import { ReconciliationDetail } from './pages/admin/ReconciliationDetail';
import { Reconciliations } from './pages/admin/Reconciliations';
import { Webhooks } from './pages/admin/Webhooks';
import { History } from './pages/History';
import { Home } from './pages/Home';
import { Login } from './pages/Login';
import { NotFound } from './pages/NotFound';
import { Register } from './pages/Register';
import { Tokens } from './pages/Tokens';
import { Topup } from './pages/Topup';
import { TopupStatus } from './pages/TopupStatus';
import { TransactionDetail } from './pages/TransactionDetail';
import { Transfer } from './pages/Transfer';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // Error 4xx (tidak ditemukan, tidak berhak) tidak akan berubah kalau diulang.
      retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 2,
      refetchOnWindowFocus: true,
      staleTime: 5_000,
    },
  },
});

function AppRoutes() {
  const { state } = useSession();

  if (state.status === 'loading') {
    return (
      <div className="splash" role="status">
        Membuka Ledger Dompet…
      </div>
    );
  }

  if (state.status === 'signed-out') {
    return (
      <Routes>
        <Route path="/daftar" element={<Register />} />
        <Route path="*" element={<Login notice={state.notice} />} />
      </Routes>
    );
  }

  const home = state.user.role === 'admin' ? '/admin/buku-besar' : '/beranda';
  return (
    <Routes>
      <Route element={<AppShell />}>
        {state.user.role === 'admin' ? (
          <>
            <Route path="/admin/buku-besar" element={<AdminLedger />} />
            <Route path="/admin/rekonsiliasi" element={<Reconciliations />} />
            <Route path="/admin/rekonsiliasi/:id" element={<ReconciliationDetail />} />
            <Route path="/admin/webhook" element={<Webhooks />} />
          </>
        ) : (
          <>
            <Route path="/beranda" element={<Home />} />
            <Route path="/topup" element={<Topup />} />
            <Route path="/topup/:orderId" element={<TopupStatus />} />
            <Route path="/transfer" element={<Transfer />} />
            <Route path="/riwayat" element={<History />} />
            <Route path="/token-api" element={<Tokens />} />
          </>
        )}
        <Route path="/riwayat/:id" element={<TransactionDetail />} />
        <Route path="/" element={<Navigate to={home} replace />} />
        <Route path="/masuk" element={<Navigate to={home} replace />} />
        <Route path="/daftar" element={<Navigate to={home} replace />} />
        <Route path="*" element={<NotFound home={home} />} />
      </Route>
    </Routes>
  );
}

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <SessionProvider>
        <HashRouter>
          <AppRoutes />
        </HashRouter>
      </SessionProvider>
    </QueryClientProvider>
  );
}
