import { useQueryClient } from '@tanstack/react-query';
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { ApiError, createClient, type ApiClient, type Me, type SessionResponse } from './api';
import { clearSession, loadSession, saveSession } from './platform';

export const DEFAULT_SERVER: string = import.meta.env.VITE_SERVER_URL ?? 'http://localhost:8090';

type State =
  | { status: 'loading' }
  | { status: 'signed-out'; notice: string | null }
  | { status: 'signed-in'; server: string; token: string; user: Me };

type SessionContextValue = {
  state: State;
  /** Klien API dengan token sesi. Hanya dipakai di layar yang butuh login. */
  api: ApiClient;
  signIn: (server: string, response: SessionResponse) => Promise<void>;
  signOut: (notice?: string) => Promise<void>;
};

const SessionContext = createContext<SessionContextValue | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const [state, setState] = useState<State>({ status: 'loading' });

  const endLocally = useCallback(
    async (notice: string | null) => {
      await clearSession();
      queryClient.clear();
      setState({ status: 'signed-out', notice });
    },
    [queryClient],
  );

  // Saat aplikasi dibuka: pakai sesi yang tersimpan, lalu pastikan ke server bahwa token masih berlaku.
  useEffect(() => {
    let cancelled = false;
    (async () => {
      const stored = await loadSession().catch(() => null);
      if (cancelled) return;
      if (!stored) {
        setState({ status: 'signed-out', notice: null });
        return;
      }
      setState({ status: 'signed-in', ...stored });
      try {
        const me = await createClient(stored.server, stored.token).get<Me>('/api/v1/me');
        if (!cancelled) setState({ status: 'signed-in', server: stored.server, token: stored.token, user: me });
      } catch (e) {
        // Server mati tidak berarti sesi berakhir; layar tetap terbuka dan menampilkan error koneksinya sendiri.
        if (!cancelled && e instanceof ApiError && e.status === 401) {
          await endLocally('Sesi sudah berakhir. Silakan masuk lagi.');
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [endLocally]);

  const signIn = useCallback(async (server: string, response: SessionResponse) => {
    const session = { server, token: response.token, user: response.user };
    await saveSession(session);
    setState({ status: 'signed-in', ...session });
  }, []);

  const signOut = useCallback(
    async (notice?: string) => {
      if (state.status === 'signed-in') {
        // Token dicabut di server. Kalau server tidak bisa dihubungi, token di perangkat tetap dihapus.
        await createClient(state.server, state.token)
          .post('/api/v1/auth/logout')
          .catch(() => undefined);
      }
      await endLocally(notice ?? null);
    },
    [state, endLocally],
  );

  const server = state.status === 'signed-in' ? state.server : DEFAULT_SERVER;
  const token = state.status === 'signed-in' ? state.token : null;
  const api = useMemo(
    () => createClient(server, token, () => void endLocally('Sesi sudah berakhir. Silakan masuk lagi.')),
    [server, token, endLocally],
  );

  const value = useMemo(() => ({ state, api, signIn, signOut }), [state, api, signIn, signOut]);
  return <SessionContext value={value}>{children}</SessionContext>;
}

export function useSession(): SessionContextValue {
  const value = useContext(SessionContext);
  if (!value) throw new Error('useSession harus dipakai di dalam SessionProvider');
  return value;
}

/** Untuk layar di dalam aplikasi: dijamin sudah login. */
export function useSignedIn() {
  const { state, api, signOut } = useSession();
  if (state.status !== 'signed-in') throw new Error('Layar ini butuh login');
  return { user: state.user, server: state.server, api, signOut };
}
