import { useMutation, useQuery } from '@tanstack/react-query';
import { ChevronRight, Server } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Button, Disclosure, DisclosurePanel } from 'react-aria-components';
import { Link } from 'react-router';
import { Alert, ErrorAlert } from '../components/ui';
import { ApiError, createClient, type Meta, type SessionResponse } from '../lib/api';
import { useSession } from '../lib/session';
import { AuthLayout, normalizeServer, useServerAddress } from './AuthLayout';

export function Login({ notice }: { notice: string | null }) {
  const { signIn } = useSession();
  const [server, setServer] = useServerAddress();
  const [serverInput, setServerInput] = useState(server);
  const [serverError, setServerError] = useState<string | null>(null);
  const [serverOpen, setServerOpen] = useState(false);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');

  const meta = useQuery({
    queryKey: ['meta', server],
    queryFn: () => createClient(server, null).get<Meta>('/api/v1/meta'),
    retry: false,
  });

  const login = useMutation({
    mutationFn: (body: { email: string; password: string } | { role: 'user' | 'admin' }) =>
      createClient(server, null).post<SessionResponse>(
        'email' in body ? '/api/v1/auth/login' : '/api/v1/auth/demo',
        body,
      ),
    onSuccess: (response) => signIn(server, response),
  });

  const applyServer = () => {
    const normalized = normalizeServer(serverInput);
    if (!normalized) {
      setServerError('Tulis alamat lengkap, misalnya http://localhost:8090.');
      return;
    }
    setServerError(null);
    setServerInput(normalized);
    setServer(normalized);
  };

  const submit = (event: FormEvent) => {
    event.preventDefault();
    login.mutate({ email, password });
  };

  const credentialsWrong = login.error instanceof ApiError && login.error.code === 'invalid_credentials';

  return (
    <AuthLayout>
      <h2>Masuk</h2>
      <p className="muted">
        Belum punya akun? <Link to="/daftar">Daftar</Link>
      </p>

      <div className="stack auth-body">
        {notice && <Alert tone="info" title={notice} live />}
        {meta.isError && (
          <ErrorAlert error={meta.error} title={`Server ${server.replace(/^https?:\/\//, '')} tidak bisa dihubungi`} />
        )}
        {login.isError && !credentialsWrong && <ErrorAlert error={login.error} title="Gagal masuk" />}

        <form className="form" onSubmit={submit} noValidate>
          <div className="field">
            <label htmlFor="email">Email</label>
            <input
              id="email"
              type="email"
              autoComplete="username"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              aria-invalid={credentialsWrong || undefined}
              aria-describedby={credentialsWrong ? 'login-error' : undefined}
              required
            />
          </div>
          <div className="field">
            <label htmlFor="password">Kata sandi</label>
            <input
              id="password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              aria-invalid={credentialsWrong || undefined}
              aria-describedby={credentialsWrong ? 'login-error' : undefined}
              required
            />
            {credentialsWrong && (
              <p id="login-error" className="error-text" role="alert">
                {login.error?.message}
              </p>
            )}
          </div>
          <button className="btn btn-block" type="submit" disabled={login.isPending}>
            {login.isPending ? 'Memeriksa…' : 'Masuk'}
          </button>
        </form>

        {meta.data?.demo_enabled && (
          <>
            <p className="divider">atau coba akun demo</p>
            <div className="btn-row">
              <button
                type="button"
                className="btn btn-secondary"
                disabled={login.isPending}
                onClick={() => login.mutate({ role: 'user' })}
              >
                Masuk sebagai Rina
              </button>
              <button
                type="button"
                className="btn btn-secondary"
                disabled={login.isPending}
                onClick={() => login.mutate({ role: 'admin' })}
              >
                Masuk sebagai admin
              </button>
            </div>
          </>
        )}

        {/* Selalu terbuka kalau server tidak bisa dihubungi, karena di situ jalan keluarnya. */}
        <Disclosure
          className="react-aria-Disclosure server"
          isExpanded={serverOpen || meta.isError}
          onExpandedChange={setServerOpen}
        >
          <Button slot="trigger" className="disclosure-trigger">
            <ChevronRight className="chevron" size={18} strokeWidth={1.9} aria-hidden="true" />
            <Server size={18} strokeWidth={1.9} aria-hidden="true" />
            Server: {server.replace(/^https?:\/\//, '')}
          </Button>
          <DisclosurePanel>
            <div className="field server-field">
              <label htmlFor="server">Alamat server API</label>
              <div className="input-row">
                <input
                  id="server"
                  type="url"
                  value={serverInput}
                  onChange={(e) => setServerInput(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') applyServer();
                  }}
                  aria-invalid={serverError ? true : undefined}
                  aria-describedby="server-hint"
                />
                <button type="button" className="btn btn-quiet" onClick={applyServer}>
                  Ganti server
                </button>
              </div>
              <p id="server-hint" className={serverError ? 'error-text' : 'hint'}>
                {serverError ??
                  'Server Ledger Dompet yang dijalankan dengan Docker Compose ada di http://localhost:8090.'}
              </p>
            </div>
          </DisclosurePanel>
        </Disclosure>
      </div>
    </AuthLayout>
  );
}
