-- Aplikasi desktop masuk lewat API, jadi butuh token sesi. Disimpan di tabel yang sama dengan token API pribadi
-- (hanya hash-nya), bedanya token sesi dibuat saat login, punya masa berlaku, dan tidak tampil di daftar token pribadi.
ALTER TABLE api_tokens
    ADD COLUMN kind       TEXT NOT NULL DEFAULT 'PRIBADI' CHECK (kind IN ('PRIBADI', 'SESI')),
    ADD COLUMN expires_at TIMESTAMPTZ;

ALTER TABLE api_tokens
    ADD CONSTRAINT sesi_punya_masa_berlaku CHECK (kind = 'PRIBADI' OR expires_at IS NOT NULL);
