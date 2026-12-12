/** Error dari server dalam bentuk problem+json, atau gagal menghubungi server sama sekali (status 0). */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: Record<string, string>;

  constructor(status: number, code: string, message: string, fieldErrors: Record<string, string> = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
  }
}

export const NETWORK_ERROR_MESSAGE =
  'Server tidak bisa dihubungi. Periksa koneksi internet atau alamat server, lalu coba lagi.';

type Problem = { detail?: unknown; code?: unknown; errors?: unknown };

/** Mengubah respons error menjadi pesan yang aman ditampilkan. Pesan dari server sudah berbahasa Indonesia. */
async function toApiError(response: Response): Promise<ApiError> {
  let problem: Problem = {};
  try {
    problem = (await response.json()) as Problem;
  } catch {
    // Bukan JSON (misalnya proxy yang mengembalikan halaman HTML). Pakai pesan umum di bawah.
  }
  const code = typeof problem.code === 'string' ? problem.code : `http_${response.status}`;
  const detail =
    typeof problem.detail === 'string' && problem.detail.length > 0
      ? problem.detail
      : `Server menjawab dengan kesalahan ${response.status}. Coba lagi sebentar lagi.`;
  const errors = problem.errors && typeof problem.errors === 'object' ? (problem.errors as Record<string, string>) : {};
  return new ApiError(response.status, code, detail, errors);
}

export type RequestOptions = { body?: unknown; headers?: Record<string, string>; signal?: AbortSignal };

export type ApiResult<T> = { data: T; headers: Headers };

/**
 * Klien API kecil di atas fetch. `onUnauthorized` dipanggil saat token ditolak (sesi berakhir),
 * supaya aplikasi bisa kembali ke layar masuk.
 */
export function createClient(server: string, token: string | null, onUnauthorized?: () => void) {
  const base = server.replace(/\/+$/, '');

  async function request<T>(method: string, path: string, options: RequestOptions = {}): Promise<ApiResult<T>> {
    const headers: Record<string, string> = { Accept: 'application/json', ...options.headers };
    if (token) headers.Authorization = `Bearer ${token}`;
    if (options.body !== undefined) headers['Content-Type'] = 'application/json';

    let response: Response;
    try {
      response = await fetch(base + path, {
        method,
        headers,
        body: options.body === undefined ? undefined : JSON.stringify(options.body),
        signal: options.signal,
      });
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') throw e;
      throw new ApiError(0, 'network', NETWORK_ERROR_MESSAGE);
    }

    if (!response.ok) {
      const error = await toApiError(response);
      if (response.status === 401 && token) onUnauthorized?.();
      throw error;
    }
    const data = response.status === 204 ? (undefined as T) : ((await response.json()) as T);
    return { data, headers: response.headers };
  }

  return {
    get: async <T>(path: string, options?: RequestOptions) => (await request<T>('GET', path, options)).data,
    post: async <T>(path: string, body?: unknown, options?: RequestOptions) =>
      (await request<T>('POST', path, { ...options, body })).data,
    postWithHeaders: <T>(path: string, body: unknown, options?: RequestOptions) =>
      request<T>('POST', path, { ...options, body }),
    delete: async (path: string) => {
      await request<void>('DELETE', path);
    },
  };
}

export type ApiClient = ReturnType<typeof createClient>;

// ---------- Bentuk data dari server (snake_case, sama persis dengan JSON-nya) ----------

type Role = 'user' | 'admin';

export type Me = { id: number; name: string; email: string; role: Role };

export type SessionResponse = { token: string; expires_at: string; user: Me };

type Limits = {
  topup_min: number;
  topup_max: number;
  transfer_min: number;
  transfer_max: number;
  wallet_max: number;
};

export type Meta = { demo_enabled: boolean; limits: Limits; quick_topup_amounts: number[] };

export type Transaction = {
  id: string;
  type: 'topup' | 'transfer';
  description: string;
  counterparty: string;
  amount: number;
  balance_after: number;
  occurred_at: string;
};

export type TransactionPage = { data: Transaction[]; next_cursor: number | null };

type TopupStatus = 'pending' | 'paid' | 'failed';

export type Topup = {
  order_id: string;
  amount: number;
  status: TopupStatus;
  created_at: string;
  settled_at: string | null;
  settled_via: 'webhook' | 'status_check' | 'reconciliation' | null;
  transaction_id: string | null;
};

export type Summary = {
  balance: number;
  max_balance: number | null;
  this_month: { incoming: number; outgoing: number; count: number };
  recent: Transaction[];
  pending_topups: Topup[];
};

export type TransactionDetail = {
  id: string;
  type: 'topup' | 'transfer';
  description: string;
  external_ref: string | null;
  occurred_at: string;
  amount: number;
  counterparty: string;
  entries: { account_code: string; account_name: string; side: 'D' | 'K'; amount: number }[];
  total_debit: number;
  total_credit: number;
};

export type Recipient = { name: string; email: string };

export type Receipt = {
  id: string;
  recipient_name: string;
  recipient_email: string;
  amount: number;
  note: string;
  occurred_at: string;
  balance_after: number;
};

export type TopupStarted = { order_id: string; payment_url: string };

export type ApiToken = { id: number; name: string; prefix: string; created_at: string; last_used_at: string | null };

export type CreatedToken = { name: string; token: string; created_at: string };

export type LedgerView = {
  totals: { debit: number; credit: number; wallet_sum: number; gateway_cash: number };
  violations: string[];
  accounts: { code: string; name: string; type: 'asset' | 'liability'; balance: number; max_balance: number | null }[];
};

export type ReconciliationRun = {
  id: number;
  business_date: string;
  started_at: string;
  finished_at: string;
  trigger: string;
  matched: number;
  auto_fixed: number;
  needs_review: number;
  invariants_ok: boolean;
  invariant_notes: string | null;
};

export type ReconciliationItem = {
  order_id: string;
  kind: 'TIDAK_ADA_DI_BUKU' | 'TIDAK_ADA_DI_GATEWAY' | 'NOMINAL_BEDA';
  gateway_amount: number | null;
  ledger_amount: number | null;
  auto_fixed: boolean;
};

export type WebhookEvent = {
  id: number;
  received_at: string;
  order_id: string | null;
  signature_valid: boolean;
  outcome: string;
};
