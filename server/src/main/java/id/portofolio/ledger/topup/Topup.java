package id.portofolio.ledger.topup;

import java.time.Instant;
import java.util.UUID;

public record Topup(
        String orderId,
        long userId,
        long amount,
        Status status,
        UUID journalId,
        Instant settledAt,
        SettledVia settledVia,
        Instant createdAt) {

    public enum Status {
        MENUNGGU,
        BERHASIL,
        GAGAL
    }

    /** Jalur yang akhirnya membukukan top-up ini. Selain WEBHOOK berarti notifikasi gateway tidak sampai. */
    public enum SettledVia {
        WEBHOOK,
        CEK_STATUS,
        REKONSILIASI
    }
}
