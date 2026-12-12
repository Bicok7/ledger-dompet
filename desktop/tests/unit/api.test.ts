import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, createClient, NETWORK_ERROR_MESSAGE } from '../../src/lib/api';
import { normalizeServer } from '../../src/pages/AuthLayout';

function respond(status: number, body: unknown, contentType = 'application/problem+json') {
  return vi.fn().mockResolvedValue(
    new Response(typeof body === 'string' ? body : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': contentType },
    }),
  );
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('createClient', () => {
  it('mengirim token dan idempotency key ke alamat yang benar', async () => {
    const fetch = respond(201, { id: 'a' }, 'application/json');
    vi.stubGlobal('fetch', fetch);

    await createClient('http://localhost:8090/', 'lds_x').postWithHeaders(
      '/api/v1/transfers',
      { amount: 1 },
      {
        headers: { 'Idempotency-Key': 'kunci-1234' },
      },
    );

    const [url, init] = fetch.mock.calls[0]!;
    expect(url).toBe('http://localhost:8090/api/v1/transfers');
    expect(init.headers).toMatchObject({
      Authorization: 'Bearer lds_x',
      'Idempotency-Key': 'kunci-1234',
      'Content-Type': 'application/json',
    });
    expect(init.body).toBe('{"amount":1}');
  });

  it('memakai pesan dan kode dari problem+json', async () => {
    vi.stubGlobal('fetch', respond(422, { code: 'insufficient_balance', detail: 'Saldo tidak cukup.' }));

    const error = await createClient('http://s', 'lds_x')
      .get('/api/v1/balance')
      .catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 422, code: 'insufficient_balance', message: 'Saldo tidak cukup.' });
  });

  it('membawa error per field dari validasi', async () => {
    vi.stubGlobal(
      'fetch',
      respond(400, { code: 'invalid_input', detail: 'Periksa lagi.', errors: { email: 'Sudah terdaftar.' } }),
    );

    const error = (await createClient('http://s', null)
      .post('/api/v1/auth/register', {})
      .catch((e: unknown) => e)) as ApiError;

    expect(error.fieldErrors).toEqual({ email: 'Sudah terdaftar.' });
  });

  it('tetap memberi pesan yang bisa dibaca kalau respons bukan JSON', async () => {
    vi.stubGlobal('fetch', respond(502, '<html>Bad gateway</html>', 'text/html'));

    const error = (await createClient('http://s', null)
      .get('/api/v1/meta')
      .catch((e: unknown) => e)) as ApiError;

    expect(error.code).toBe('http_502');
    expect(error.message).toContain('502');
  });

  it('membedakan server mati (status 0) dari penolakan', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));

    const error = (await createClient('http://s', null)
      .get('/api/v1/meta')
      .catch((e: unknown) => e)) as ApiError;

    expect(error.status).toBe(0);
    expect(error.message).toBe(NETWORK_ERROR_MESSAGE);
  });

  it('memberi tahu aplikasi saat token sesi ditolak', async () => {
    vi.stubGlobal('fetch', respond(401, { code: 'unauthorized', detail: 'Sesi berakhir.' }));
    const onUnauthorized = vi.fn();

    await createClient('http://s', 'lds_lama', onUnauthorized)
      .get('/api/v1/me')
      .catch(() => undefined);

    expect(onUnauthorized).toHaveBeenCalledOnce();
  });

  it('tidak menganggap salah kata sandi sebagai sesi berakhir', async () => {
    vi.stubGlobal('fetch', respond(401, { code: 'invalid_credentials', detail: 'Email atau kata sandi salah.' }));
    const onUnauthorized = vi.fn();

    await createClient('http://s', null, onUnauthorized)
      .post('/api/v1/auth/login', {})
      .catch(() => undefined);

    expect(onUnauthorized).not.toHaveBeenCalled();
  });
});

describe('normalizeServer', () => {
  it.each([
    ['http://localhost:8090/', 'http://localhost:8090'],
    ['  https://dompet.example.com  ', 'https://dompet.example.com'],
  ])('%j → %j', (input, expected) => {
    expect(normalizeServer(input)).toBe(expected);
  });

  it.each(['localhost:8090', 'file:///C:/rahasia', 'javascript:alert(1)', ''])('menolak %j', (input) => {
    expect(normalizeServer(input)).toBeNull();
  });
});
