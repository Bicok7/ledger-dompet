package id.portofolio.ledger.topup;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TopupRepository {

    private final JdbcClient jdbc;

    public TopupRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String orderId, long userId, long amount, Instant createdAt) {
        jdbc.sql("""
                        INSERT INTO topups (order_id, user_id, amount, status, created_at)
                        VALUES (:order, :user, :amount, 'MENUNGGU', :at)""")
                .param("order", orderId)
                .param("user", userId)
                .param("amount", amount)
                .param("at", Timestamp.from(createdAt))
                .update();
    }

    public Optional<Topup> find(String orderId) {
        return jdbc.sql("SELECT * FROM topups WHERE order_id = :order")
                .param("order", orderId)
                .query(TopupRepository::map)
                .optional();
    }

    /** Dikunci supaya webhook, cek status, dan rekonsiliasi yang datang bersamaan tidak membukukan dua kali. */
    public Optional<Topup> lock(String orderId) {
        return jdbc.sql("SELECT * FROM topups WHERE order_id = :order FOR UPDATE")
                .param("order", orderId)
                .query(TopupRepository::map)
                .optional();
    }

    public void markSettled(String orderId, UUID journalId, Instant settledAt, Topup.SettledVia via) {
        jdbc.sql("""
                        UPDATE topups SET status = 'BERHASIL', journal_id = :journal, settled_at = :at, settled_via = :via
                         WHERE order_id = :order""")
                .param("journal", journalId)
                .param("at", Timestamp.from(settledAt))
                .param("via", via.name())
                .param("order", orderId)
                .update();
    }

    public void markFailed(String orderId) {
        jdbc.sql("UPDATE topups SET status = 'GAGAL' WHERE order_id = :order AND status = 'MENUNGGU'")
                .param("order", orderId)
                .update();
    }

    public List<Topup> recentForUser(long userId, int limit) {
        return jdbc.sql("SELECT * FROM topups WHERE user_id = :user ORDER BY created_at DESC LIMIT :limit")
                .param("user", userId)
                .param("limit", limit)
                .query(TopupRepository::map)
                .list();
    }

    public long pendingSum(long userId, Instant since) {
        return jdbc.sql("SELECT coalesce(sum(amount), 0) FROM topups WHERE user_id = :user AND status = 'MENUNGGU' AND created_at >= :since")
                .param("user", userId)
                .param("since", Timestamp.from(since))
                .query(Long.class)
                .single();
    }

    /** Top-up yang sudah dibukukan dengan waktu lunas (menurut gateway) di rentang [from, to). */
    public List<Topup> settledBetween(Instant from, Instant to) {
        return jdbc.sql("SELECT * FROM topups WHERE status = 'BERHASIL' AND settled_at >= :from AND settled_at < :to")
                .param("from", Timestamp.from(from))
                .param("to", Timestamp.from(to))
                .query(TopupRepository::map)
                .list();
    }

    static Topup map(ResultSet rs, int row) throws SQLException {
        Timestamp settled = rs.getTimestamp("settled_at");
        String via = rs.getString("settled_via");
        return new Topup(
                rs.getString("order_id"),
                rs.getLong("user_id"),
                rs.getLong("amount"),
                Topup.Status.valueOf(rs.getString("status")),
                rs.getObject("journal_id", UUID.class),
                settled == null ? null : settled.toInstant(),
                via == null ? null : Topup.SettledVia.valueOf(via),
                rs.getTimestamp("created_at").toInstant());
    }
}
