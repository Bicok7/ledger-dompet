package id.portofolio.ledger.transfer;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Menyimpan hasil pertama dari setiap idempotency key.
 *
 * <p>Cara kerjanya bergantung pada unique index Postgres: {@link #claim} menyisipkan baris di awal transaksi.
 * Permintaan kedua dengan key yang sama akan tertahan di INSERT itu sampai transaksi pertama selesai,
 * lalu membaca hasil yang sudah tersimpan. Tidak ada jendela waktu di mana keduanya sama-sama menjalankan transfer.
 */
@Repository
public class IdempotencyStore {

    private final JdbcClient jdbc;

    public IdempotencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public sealed interface Claim {
        /** Key baru: jalankan permintaannya, lalu panggil {@link #complete}. */
        record Fresh() implements Claim {}

        /** Key sudah pernah dipakai. */
        record Existing(String requestHash, int status, String body) implements Claim {}
    }

    public Claim claim(long userId, String key, String requestHash) {
        int inserted = jdbc.sql("""
                        INSERT INTO idempotency_keys (user_id, key, request_hash)
                        VALUES (:user, :key, :hash)
                        ON CONFLICT (user_id, key) DO NOTHING""")
                .param("user", userId)
                .param("key", key)
                .param("hash", requestHash)
                .update();
        if (inserted == 1) return new Claim.Fresh();
        return jdbc.sql("SELECT request_hash, status_code, response_body FROM idempotency_keys WHERE user_id = :user AND key = :key")
                .param("user", userId)
                .param("key", key)
                .query((rs, i) -> new Claim.Existing(rs.getString(1), rs.getInt(2), rs.getString(3)))
                .single();
    }

    public void complete(long userId, String key, int status, String body, UUID journalId) {
        jdbc.sql("""
                        UPDATE idempotency_keys SET status_code = :status, response_body = :body, journal_id = :journal
                         WHERE user_id = :user AND key = :key""")
                .param("status", status)
                .param("body", body)
                .param("journal", journalId)
                .param("user", userId)
                .param("key", key)
                .update();
    }

    /** Key disimpan 24 jam, sama seperti kebanyakan API pembayaran. Setelah itu key yang sama dianggap baru. */
    public int deleteOlderThan(Instant now, Duration age) {
        return jdbc.sql("DELETE FROM idempotency_keys WHERE created_at < :cutoff")
                .param("cutoff", Timestamp.from(now.minus(age)))
                .update();
    }
}
