package id.portofolio.ledger.ledger;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Bacaan untuk riwayat dan detail transaksi. Tidak pernah menulis. */
@Repository
public class StatementRepository {

    private final JdbcClient jdbc;

    public StatementRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public enum Direction {
        SEMUA,
        MASUK,
        KELUAR
    }

    /**
     * Satu baris riwayat dari sudut pandang satu dompet.
     *
     * @param amount       positif untuk uang masuk, negatif untuk uang keluar
     * @param counterparty nama pemilik dompet lawan transaksi, atau nama akun sistem untuk top-up
     */
    public record Line(
            long entryId,
            UUID journalId,
            JournalDraft.Kind kind,
            String description,
            Instant occurredAt,
            long amount,
            long balanceAfter,
            String counterparty) {}

    /** Riwayat dengan paginasi keyset: {@code before} adalah entryId terakhir di halaman sebelumnya. */
    public List<Line> history(long accountId, Direction direction, Long before, int limit) {
        // Dompet adalah akun kewajiban: kredit berarti uang masuk, debit berarti uang keluar.
        String sideFilter = switch (direction) {
            case SEMUA -> "";
            case MASUK -> "AND e.side = 'K'";
            case KELUAR -> "AND e.side = 'D'";
        };
        return jdbc.sql("""
                        SELECT e.id, e.side, e.amount, e.balance_after,
                               j.id AS journal_id, j.kind, j.description, j.occurred_at,
                               (SELECT a.name FROM entries o JOIN accounts a ON a.id = o.account_id
                                 WHERE o.journal_id = j.id AND o.account_id <> e.account_id
                                 ORDER BY o.id LIMIT 1) AS counterparty
                          FROM entries e
                          JOIN journals j ON j.id = e.journal_id
                         WHERE e.account_id = :account
                           AND (CAST(:before AS BIGINT) IS NULL OR e.id < :before)
                        """ + sideFilter + """
                         ORDER BY e.id DESC
                         LIMIT :limit""")
                .param("account", accountId)
                .param("before", before)
                .param("limit", limit)
                .query((rs, i) -> new Line(
                        rs.getLong("id"),
                        rs.getObject("journal_id", UUID.class),
                        JournalDraft.Kind.valueOf(rs.getString("kind")),
                        rs.getString("description"),
                        rs.getTimestamp("occurred_at").toInstant(),
                        "K".equals(rs.getString("side")) ? rs.getLong("amount") : -rs.getLong("amount"),
                        rs.getLong("balance_after"),
                        stripWalletPrefix(rs.getString("counterparty"))))
                .list();
    }

    public record MonthSummary(long incoming, long outgoing, int count) {}

    public MonthSummary summarySince(long accountId, Instant since) {
        return jdbc.sql("""
                        SELECT coalesce(sum(e.amount) FILTER (WHERE e.side = 'K'), 0) AS incoming,
                               coalesce(sum(e.amount) FILTER (WHERE e.side = 'D'), 0) AS outgoing,
                               count(*) AS n
                          FROM entries e JOIN journals j ON j.id = e.journal_id
                         WHERE e.account_id = :account AND j.occurred_at >= :since""")
                .param("account", accountId)
                .param("since", Timestamp.from(since))
                .query((rs, i) -> new MonthSummary(rs.getLong("incoming"), rs.getLong("outgoing"), rs.getInt("n")))
                .single();
    }

    public record Journal(UUID id, JournalDraft.Kind kind, String description, String externalRef, Instant occurredAt) {}

    public record Entry(long accountId, String accountCode, String accountName, Long ownerUserId, Side side, long amount) {}

    public Optional<Journal> findJournal(UUID id) {
        return jdbc.sql("SELECT * FROM journals WHERE id = :id")
                .param("id", id)
                .query((rs, i) -> new Journal(
                        rs.getObject("id", UUID.class),
                        JournalDraft.Kind.valueOf(rs.getString("kind")),
                        rs.getString("description"),
                        rs.getString("external_ref"),
                        rs.getTimestamp("occurred_at").toInstant()))
                .optional();
    }

    public List<Entry> entries(UUID journalId) {
        return jdbc.sql("""
                        SELECT e.account_id, a.code, a.name, a.user_id, e.side, e.amount
                          FROM entries e JOIN accounts a ON a.id = e.account_id
                         WHERE e.journal_id = :id
                         ORDER BY e.side, e.id""")
                .param("id", journalId)
                .query((rs, i) -> {
                    long owner = rs.getLong("user_id");
                    return new Entry(
                            rs.getLong("account_id"),
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.wasNull() ? null : owner,
                            Side.valueOf(rs.getString("side")),
                            rs.getLong("amount"));
                })
                .list();
    }

    private static String stripWalletPrefix(String accountName) {
        if (accountName == null) return "";
        return accountName.startsWith("Dompet ") ? accountName.substring("Dompet ".length()) : accountName;
    }
}
