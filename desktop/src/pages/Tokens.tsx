import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Button, Dialog, DialogTrigger, Heading, Modal, ModalOverlay } from 'react-aria-components';
import { Alert, ErrorAlert, Loading, PageHead } from '../components/ui';
import { ApiError, type ApiToken, type CreatedToken } from '../lib/api';
import { formatDateTime } from '../lib/dates';
import { useSignedIn } from '../lib/session';

export function Tokens() {
  const { api, server } = useSignedIn();
  const queryClient = useQueryClient();
  const [name, setName] = useState('');
  const [copied, setCopied] = useState(false);

  const tokens = useQuery({ queryKey: ['tokens'], queryFn: () => api.get<ApiToken[]>('/api/v1/tokens') });

  const create = useMutation({
    mutationFn: (tokenName: string) => api.post<CreatedToken>('/api/v1/tokens', { name: tokenName }),
    onSuccess: () => {
      setName('');
      setCopied(false);
      revoke.reset();
      void queryClient.invalidateQueries({ queryKey: ['tokens'] });
    },
  });

  const revoke = useMutation({
    mutationFn: (token: ApiToken) => api.delete(`/api/v1/tokens/${token.id}`),
    onSuccess: () => {
      create.reset();
      void queryClient.invalidateQueries({ queryKey: ['tokens'] });
    },
  });

  const submit = (event: FormEvent) => {
    event.preventDefault();
    create.mutate(name);
  };

  const copy = async (token: string) => {
    try {
      await navigator.clipboard.writeText(token);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  };

  const nameError = create.error instanceof ApiError ? (create.error.fieldErrors.name ?? null) : null;
  const created = create.data;

  return (
    <div className="page">
      <PageHead
        title="Token API"
        description="Untuk memakai dompet dari program lain, misalnya skrip atau aplikasi kasir."
      />

      <div className="stack">
        {created && (
          <Alert
            tone="success"
            title="Token dibuat. Simpan sekarang, karena token ini tidak akan ditampilkan lagi."
            live
          >
            <div className="secret">
              <code>{created.token}</code>
              <button type="button" className="btn btn-quiet" onClick={() => void copy(created.token)}>
                {copied ? 'Tersalin' : 'Salin'}
              </button>
            </div>
          </Alert>
        )}
        {revoke.isSuccess && <Alert tone="success" title="Token dicabut dan tidak bisa dipakai lagi." live />}
        {revoke.isError && <ErrorAlert error={revoke.error} title="Token belum dicabut" />}

        <div className="grid-2">
          <section className="card" aria-labelledby="aktif">
            <div className="card-head">
              <h2 id="aktif">Token aktif</h2>
            </div>
            {tokens.isPending && <Loading />}
            {tokens.isError && <ErrorAlert error={tokens.error} />}
            {tokens.data?.length === 0 && <p className="empty">Belum ada token.</p>}
            {tokens.data && tokens.data.length > 0 && (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th scope="col">Nama</th>
                      <th scope="col">Terakhir dipakai</th>
                      <th scope="col">
                        <span className="visually-hidden">Aksi</span>
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {tokens.data.map((t) => (
                      <tr key={t.id}>
                        <td>
                          {t.name}
                          <br />
                          <span className="muted mono">{t.prefix}…</span>
                        </td>
                        <td>{t.last_used_at ? formatDateTime(t.last_used_at) : 'Belum pernah'}</td>
                        <td className="num">
                          {/* Mencabut tidak bisa dibatalkan, jadi minta konfirmasi dulu. */}
                          <DialogTrigger>
                            <Button className="btn btn-secondary" aria-label={`Cabut token ${t.name}`}>
                              Cabut
                            </Button>
                            <ModalOverlay className="modal-overlay" isDismissable>
                              <Modal className="modal">
                                <Dialog className="dialog" role="alertdialog">
                                  {({ close }) => (
                                    <>
                                      <Heading slot="title">Cabut token {t.name}?</Heading>
                                      <p>
                                        Program yang memakai token <span className="mono">{t.prefix}…</span> langsung
                                        ditolak server. Token yang sudah dicabut tidak bisa diaktifkan lagi.
                                      </p>
                                      <div className="btn-row">
                                        <Button className="btn btn-secondary" onPress={close} autoFocus>
                                          Batal
                                        </Button>
                                        <Button
                                          className="btn btn-danger"
                                          isDisabled={revoke.isPending}
                                          onPress={() => revoke.mutate(t, { onSettled: close })}
                                        >
                                          Cabut token
                                        </Button>
                                      </div>
                                    </>
                                  )}
                                </Dialog>
                              </Modal>
                            </ModalOverlay>
                          </DialogTrigger>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section className="card" aria-labelledby="buat">
            <div className="card-head">
              <h2 id="buat">Buat token</h2>
            </div>
            {create.isError && !nameError && <ErrorAlert error={create.error} title="Token belum dibuat" />}
            <form className="form" onSubmit={submit} noValidate>
              <div className="field">
                <label htmlFor="nama-token">Nama token</label>
                <input
                  id="nama-token"
                  type="text"
                  maxLength={60}
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  aria-invalid={nameError ? true : undefined}
                  aria-describedby={nameError ? 'nama-token-hint nama-token-error' : 'nama-token-hint'}
                />
                <p id="nama-token-hint" className="hint">
                  Untuk mengingat token ini dipakai di mana.
                </p>
                {nameError && (
                  <p id="nama-token-error" className="error-text">
                    {nameError}
                  </p>
                )}
              </div>
              <button className="btn" type="submit" disabled={create.isPending}>
                Buat token
              </button>
            </form>
          </section>
        </div>

        <section className="card" aria-labelledby="contoh">
          <div className="card-head">
            <div>
              <h2 id="contoh">Contoh pemakaian</h2>
              <p>
                Header <code>Idempotency-Key</code> wajib untuk transfer. Kirim ulang dengan key yang sama kalau koneksi
                putus; transfernya tidak akan dobel.
              </p>
            </div>
          </div>
          <pre tabIndex={0} aria-label="Contoh perintah curl">
            <code>{`curl ${server}/api/v1/balance -H 'Authorization: Bearer ldk_...'

curl ${server}/api/v1/transfers \\
  -H 'Authorization: Bearer ldk_...' \\
  -H 'Idempotency-Key: 6f1c2b9e-transfer-kopi' \\
  -H 'Content-Type: application/json' \\
  -d '{"recipient_email":"budi@demo.test","amount":25000,"note":"Kopi"}'`}</code>
          </pre>
        </section>
      </div>
    </div>
  );
}
