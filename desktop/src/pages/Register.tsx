import { useMutation } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { ErrorAlert } from '../components/ui';
import { ApiError, createClient, type SessionResponse } from '../lib/api';
import { useSession } from '../lib/session';
import { AuthLayout, useServerAddress } from './AuthLayout';

type Fields = { name: string; email: string; password: string };

export function Register() {
  const { signIn } = useSession();
  const [server] = useServerAddress();
  const [fields, setFields] = useState<Fields>({ name: '', email: '', password: '' });

  const register = useMutation({
    mutationFn: (body: Fields) => createClient(server, null).post<SessionResponse>('/api/v1/auth/register', body),
    onSuccess: (response) => signIn(server, response),
  });

  const errors = register.error instanceof ApiError ? register.error.fieldErrors : {};
  const otherError = register.isError && Object.keys(errors).length === 0;

  const submit = (event: FormEvent) => {
    event.preventDefault();
    register.mutate(fields);
  };

  const field = (key: keyof Fields, label: string, type: string, autoComplete: string, hint?: string) => {
    const error = errors[key];
    const describedBy = [hint ? `${key}-hint` : null, error ? `${key}-error` : null].filter(Boolean).join(' ');
    return (
      <div className="field">
        <label htmlFor={key}>{label}</label>
        <input
          id={key}
          type={type}
          autoComplete={autoComplete}
          value={fields[key]}
          onChange={(e) => setFields({ ...fields, [key]: e.target.value })}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy || undefined}
          required
        />
        {hint && (
          <p id={`${key}-hint`} className="hint">
            {hint}
          </p>
        )}
        {error && (
          <p id={`${key}-error`} className="error-text">
            {error}
          </p>
        )}
      </div>
    );
  };

  return (
    <AuthLayout>
      <h2>Buat akun</h2>
      <p className="muted">
        Sudah punya akun? <Link to="/">Masuk</Link>
      </p>
      <div className="stack auth-body">
        {otherError && <ErrorAlert error={register.error} title="Pendaftaran gagal" />}
        <form className="form" onSubmit={submit} noValidate>
          {field('name', 'Nama', 'text', 'name')}
          {field('email', 'Email', 'email', 'email')}
          {field('password', 'Kata sandi', 'password', 'new-password', 'Minimal 10 karakter.')}
          <button className="btn btn-block" type="submit" disabled={register.isPending}>
            {register.isPending ? 'Membuat akun…' : 'Buat akun'}
          </button>
        </form>
        <p className="hint">Dompet baru langsung tersedia dengan saldo Rp 0.</p>
      </div>
    </AuthLayout>
  );
}
