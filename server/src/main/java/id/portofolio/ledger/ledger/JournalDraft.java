package id.portofolio.ledger.ledger;

import java.time.Instant;
import java.util.List;

/**
 * Jurnal yang akan dibukukan.
 *
 * @param externalRef   order_id gateway untuk top-up, null untuk transfer
 * @param enforceLimits false untuk top-up: uang yang sudah diterima gateway harus masuk dompet,
 *                      walau saldonya jadi melewati batas
 */
public record JournalDraft(
        Kind kind,
        String description,
        String externalRef,
        Long createdBy,
        Instant occurredAt,
        boolean enforceLimits,
        List<Line> lines) {

    public enum Kind {
        TOPUP,
        TRANSFER
    }

    public record Line(long accountId, Side side, long amount) {}

    public long total(Side side) {
        return lines.stream().filter(l -> l.side() == side).mapToLong(Line::amount).sum();
    }
}
