-- Semua nominal dalam rupiah utuh (BIGINT). Rupiah tidak memakai sen dalam praktik,
-- dan bilangan bulat menghindari galat pembulatan yang muncul di tipe floating point.

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         TEXT        NOT NULL,
    name          TEXT        NOT NULL,
    password_hash TEXT        NOT NULL,
    role          TEXT        NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX users_email_key ON users (lower(email));

-- Akun buku besar. Saldo disimpan menurut sisi normal akun:
-- akun ASET bertambah di debit, akun KEWAJIBAN (dompet pengguna) bertambah di kredit.
CREATE TABLE accounts (
    id             BIGSERIAL PRIMARY KEY,
    code           TEXT        NOT NULL UNIQUE,
    name           TEXT        NOT NULL,
    type           TEXT        NOT NULL CHECK (type IN ('ASET', 'KEWAJIBAN')),
    user_id        BIGINT      UNIQUE REFERENCES users (id),
    balance        BIGINT      NOT NULL DEFAULT 0,
    allow_negative BOOLEAN     NOT NULL DEFAULT false,
    -- Batas saldo untuk dompet pengguna. Hanya dipakai untuk transfer masuk; top-up yang sudah dibayar
    -- tetap dibukukan walau melewati batas, karena uangnya sudah diterima gateway.
    max_balance    BIGINT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Jaring pengaman terakhir: kalaupun logika aplikasi salah, saldo dompet tidak bisa minus.
    CONSTRAINT balance_not_negative CHECK (allow_negative OR balance >= 0)
);

-- Uang yang diterima lewat payment gateway. Lawan dari semua saldo dompet pengguna.
INSERT INTO accounts (code, name, type, allow_negative)
VALUES ('kas:gateway', 'Kas di payment gateway', 'ASET', false);

CREATE TABLE journals (
    id           UUID PRIMARY KEY,
    kind         TEXT        NOT NULL CHECK (kind IN ('TOPUP', 'TRANSFER')),
    description  TEXT        NOT NULL,
    -- Untuk top-up: order_id di gateway. UNIQUE supaya satu pembayaran tidak bisa dibukukan dua kali,
    -- apa pun jalurnya (webhook, cek status, atau rekonsiliasi).
    external_ref TEXT UNIQUE,
    created_by   BIGINT REFERENCES users (id),
    occurred_at  TIMESTAMPTZ NOT NULL
);

CREATE TABLE entries (
    id            BIGSERIAL PRIMARY KEY,
    journal_id    UUID   NOT NULL REFERENCES journals (id),
    account_id    BIGINT NOT NULL REFERENCES accounts (id),
    side          CHAR(1) NOT NULL CHECK (side IN ('D', 'K')),
    amount        BIGINT NOT NULL CHECK (amount > 0),
    balance_after BIGINT NOT NULL
);

CREATE INDEX entries_journal_idx ON entries (journal_id);
CREATE INDEX entries_account_idx ON entries (account_id, id DESC);

-- Setiap jurnal wajib seimbang (total debit = total kredit) dan punya minimal dua baris.
-- Diperiksa saat COMMIT (DEFERRABLE INITIALLY DEFERRED), karena baris-barisnya disisipkan satu per satu.
CREATE FUNCTION check_journal_balanced() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    jid    UUID;
    debit  BIGINT;
    credit BIGINT;
    lines  INT;
BEGIN
    -- Dua cabang terpisah: PL/pgSQL menolak NEW.journal_id saat trigger dipanggil dari tabel journals.
    IF TG_TABLE_NAME = 'journals' THEN
        jid := NEW.id;
    ELSE
        jid := NEW.journal_id;
    END IF;

    SELECT coalesce(sum(amount) FILTER (WHERE side = 'D'), 0),
           coalesce(sum(amount) FILTER (WHERE side = 'K'), 0),
           count(*)
    INTO debit, credit, lines
    FROM entries
    WHERE journal_id = jid;

    IF lines < 2 OR debit <> credit THEN
        RAISE EXCEPTION 'Jurnal % tidak seimbang: debit %, kredit %, % baris', jid, debit, credit, lines
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER journals_balanced
    AFTER INSERT ON journals DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_journal_balanced();

CREATE CONSTRAINT TRIGGER entries_balanced
    AFTER INSERT ON entries DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_journal_balanced();

-- Buku besar hanya boleh ditambah. Koreksi dilakukan dengan jurnal baru, bukan dengan mengubah yang lama.
CREATE FUNCTION reject_ledger_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'Tabel % hanya boleh ditambah (append-only)', TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER journals_append_only
    BEFORE UPDATE OR DELETE ON journals FOR EACH ROW EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER entries_append_only
    BEFORE UPDATE OR DELETE ON entries FOR EACH ROW EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER journals_no_truncate
    BEFORE TRUNCATE ON journals FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER entries_no_truncate
    BEFORE TRUNCATE ON entries FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();

-- Idempotency key per pengguna. Respons pertama disimpan dan dikirim ulang apa adanya
-- kalau permintaan yang sama datang lagi (misalnya klien mengulang karena timeout).
-- Baris disisipkan di awal transaksi transfer dan diisi di akhir transaksi yang sama, jadi
-- status_code yang masih NULL tidak pernah terlihat oleh transaksi lain.
CREATE TABLE idempotency_keys (
    user_id       BIGINT      NOT NULL REFERENCES users (id),
    key           TEXT        NOT NULL,
    request_hash  TEXT        NOT NULL,
    status_code   INT,
    response_body TEXT,
    journal_id    UUID REFERENCES journals (id),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, key)
);

CREATE INDEX idempotency_keys_created_idx ON idempotency_keys (created_at);

CREATE TABLE topups (
    order_id   TEXT PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id),
    amount     BIGINT      NOT NULL CHECK (amount > 0),
    status     TEXT        NOT NULL CHECK (status IN ('MENUNGGU', 'BERHASIL', 'GAGAL')),
    journal_id UUID REFERENCES journals (id),
    -- Waktu lunas menurut gateway, bukan waktu webhook diterima. Rekonsiliasi harian memakai tanggal ini.
    settled_at TIMESTAMPTZ,
    settled_via TEXT CHECK (settled_via IN ('WEBHOOK', 'CEK_STATUS', 'REKONSILIASI')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((status = 'BERHASIL') = (journal_id IS NOT NULL))
);

CREATE INDEX topups_user_idx ON topups (user_id, created_at DESC);
CREATE INDEX topups_settled_idx ON topups (settled_at);

CREATE TABLE webhook_events (
    id              BIGSERIAL PRIMARY KEY,
    received_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    order_id        TEXT,
    payload         TEXT        NOT NULL,
    signature_valid BOOLEAN     NOT NULL,
    outcome         TEXT        NOT NULL
);

CREATE TABLE api_tokens (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT      NOT NULL REFERENCES users (id),
    name         TEXT        NOT NULL,
    -- Yang disimpan hanya hash SHA-256; token aslinya ditampilkan sekali saat dibuat.
    token_hash   TEXT        NOT NULL UNIQUE,
    prefix       TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at TIMESTAMPTZ,
    revoked_at   TIMESTAMPTZ
);

CREATE TABLE reconciliation_runs (
    id           BIGSERIAL PRIMARY KEY,
    business_date DATE        NOT NULL,
    started_at   TIMESTAMPTZ NOT NULL,
    finished_at  TIMESTAMPTZ NOT NULL,
    trigger      TEXT        NOT NULL CHECK (trigger IN ('JADWAL', 'MANUAL')),
    matched      INT         NOT NULL,
    auto_fixed   INT         NOT NULL,
    needs_review INT         NOT NULL,
    -- Hasil pemeriksaan invarian buku besar saat rekonsiliasi berjalan.
    invariants_ok BOOLEAN    NOT NULL,
    invariant_notes TEXT     NOT NULL DEFAULT ''
);

CREATE TABLE reconciliation_items (
    id               BIGSERIAL PRIMARY KEY,
    run_id           BIGINT NOT NULL REFERENCES reconciliation_runs (id),
    order_id         TEXT   NOT NULL,
    kind             TEXT   NOT NULL CHECK (kind IN ('TIDAK_ADA_DI_BUKU', 'TIDAK_ADA_DI_GATEWAY', 'NOMINAL_BEDA')),
    gateway_amount   BIGINT,
    ledger_amount    BIGINT,
    resolution       TEXT   NOT NULL CHECK (resolution IN ('DIBUKUKAN_OTOMATIS', 'PERLU_DICEK'))
);

-- Sisi "payment gateway" disimulasikan di skema terpisah. Hanya paket `gateway` yang menyentuh tabel ini;
-- bagian dompet berbicara dengannya lewat HTTP, sama seperti ke gateway sungguhan (dicek ArchitectureTest).
CREATE SCHEMA gateway_sim;

CREATE TABLE gateway_sim.charges (
    order_id       TEXT PRIMARY KEY,
    transaction_id UUID        NOT NULL UNIQUE,
    amount         BIGINT      NOT NULL CHECK (amount > 0),
    status         TEXT        NOT NULL CHECK (status IN ('pending', 'settlement', 'cancel')),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    settled_at     TIMESTAMPTZ
);

CREATE TABLE gateway_sim.deliveries (
    id          BIGSERIAL PRIMARY KEY,
    order_id    TEXT        NOT NULL REFERENCES gateway_sim.charges (order_id),
    sent_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    http_status INT,
    note        TEXT        NOT NULL
);
