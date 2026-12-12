package id.portofolio.ledger.reconciliation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationRepository {

    private final JdbcClient jdbc;

    public ReconciliationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record NewRun(
            LocalDate businessDate,
            Timestamp startedAt,
            Timestamp finishedAt,
            ReconciliationService.Trigger trigger,
            int matched,
            int autoFixed,
            int needsReview,
            boolean invariantsOk,
            String invariantNotes) {}

    public record Item(String orderId, Reconciler.Kind kind, Long gatewayAmount, Long ledgerAmount, boolean autoFixed) {}

    public record Run(
            long id,
            LocalDate businessDate,
            Instant startedAt,
            Instant finishedAt,
            String trigger,
            int matched,
            int autoFixed,
            int needsReview,
            boolean invariantsOk,
            String invariantNotes) {

        public boolean clean() {
            return autoFixed == 0 && needsReview == 0 && invariantsOk;
        }
    }

    long insert(NewRun run) {
        return jdbc.sql("""
                        INSERT INTO reconciliation_runs
                            (business_date, started_at, finished_at, trigger, matched, auto_fixed, needs_review, invariants_ok, invariant_notes)
                        VALUES (:date, :started, :finished, :trigger, :matched, :fixed, :review, :ok, :notes)
                        RETURNING id""")
                .param("date", run.businessDate())
                .param("started", run.startedAt())
                .param("finished", run.finishedAt())
                .param("trigger", run.trigger().name())
                .param("matched", run.matched())
                .param("fixed", run.autoFixed())
                .param("review", run.needsReview())
                .param("ok", run.invariantsOk())
                .param("notes", run.invariantNotes())
                .query(Long.class)
                .single();
    }

    void insertItems(long runId, List<Item> items) {
        for (Item item : items) {
            jdbc.sql("""
                            INSERT INTO reconciliation_items (run_id, order_id, kind, gateway_amount, ledger_amount, resolution)
                            VALUES (:run, :order, :kind, :gw, :ledger, :resolution)""")
                    .param("run", runId)
                    .param("order", item.orderId())
                    .param("kind", item.kind().name())
                    .param("gw", item.gatewayAmount())
                    .param("ledger", item.ledgerAmount())
                    .param("resolution", item.autoFixed() ? "DIBUKUKAN_OTOMATIS" : "PERLU_DICEK")
                    .update();
        }
    }

    public List<Run> recent(int limit) {
        return jdbc.sql("SELECT * FROM reconciliation_runs ORDER BY id DESC LIMIT :limit")
                .param("limit", limit)
                .query((rs, i) -> mapRun(rs))
                .list();
    }

    public Optional<Run> find(long id) {
        return jdbc.sql("SELECT * FROM reconciliation_runs WHERE id = :id").param("id", id).query((rs, i) -> mapRun(rs)).optional();
    }

    public List<Item> items(long runId) {
        return jdbc.sql("SELECT * FROM reconciliation_items WHERE run_id = :run ORDER BY id")
                .param("run", runId)
                .query((rs, i) -> {
                    long gw = rs.getLong("gateway_amount");
                    Long gateway = rs.wasNull() ? null : gw;
                    long ld = rs.getLong("ledger_amount");
                    Long ledger = rs.wasNull() ? null : ld;
                    return new Item(
                            rs.getString("order_id"),
                            Reconciler.Kind.valueOf(rs.getString("kind")),
                            gateway,
                            ledger,
                            "DIBUKUKAN_OTOMATIS".equals(rs.getString("resolution")));
                })
                .list();
    }

    private static Run mapRun(ResultSet rs) throws SQLException {
        return new Run(
                rs.getLong("id"),
                rs.getObject("business_date", LocalDate.class),
                rs.getTimestamp("started_at").toInstant(),
                rs.getTimestamp("finished_at").toInstant(),
                rs.getString("trigger"),
                rs.getInt("matched"),
                rs.getInt("auto_fixed"),
                rs.getInt("needs_review"),
                rs.getBoolean("invariants_ok"),
                rs.getString("invariant_notes"));
    }
}
