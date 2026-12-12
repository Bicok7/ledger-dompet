package id.portofolio.ledger.topup;

import com.fasterxml.jackson.annotation.JsonProperty;
import id.portofolio.ledger.common.PaymentSignature;
import id.portofolio.ledger.config.AppProperties;
import java.time.DateTimeException;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Menerima notifikasi pembayaran dari gateway. Endpoint ini publik, jadi satu-satunya bukti keaslian
 * adalah tanda tangan. Notifikasi yang sama boleh datang berkali-kali; gateway mengulang kalau tidak mendapat 2xx.
 */
@RestController
public class PaymentWebhookController {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookController.class);

    private final TopupService topups;
    private final JsonMapper json;
    private final JdbcClient jdbc;
    private final String serverKey;

    public PaymentWebhookController(TopupService topups, JsonMapper json, JdbcClient jdbc, AppProperties props) {
        this.topups = topups;
        this.json = json;
        this.jdbc = jdbc;
        this.serverKey = props.gateway().serverKey();
    }

    record Notification(
            @JsonProperty("order_id") String orderId,
            @JsonProperty("status_code") String statusCode,
            @JsonProperty("gross_amount") String grossAmount,
            @JsonProperty("signature_key") String signatureKey,
            @JsonProperty("transaction_status") String transactionStatus,
            @JsonProperty("settlement_time") String settlementTime) {}

    // Body dibaca sebagai teks mentah supaya bisa disimpan apa adanya untuk audit.
    @PostMapping(path = "/api/webhooks/payment", consumes = "application/json")
    public ResponseEntity<String> receive(@RequestBody String body) {
        Notification n;
        try {
            n = json.readValue(body, Notification.class);
        } catch (JacksonException e) {
            record(null, body, false, "JSON_TIDAK_VALID");
            return ResponseEntity.badRequest().body("JSON tidak valid");
        }

        boolean valid = n.orderId() != null
                && PaymentSignature.verify(n.orderId(), n.statusCode(), n.grossAmount(), serverKey, n.signatureKey());
        if (!valid) {
            record(n.orderId(), body, false, "TANDA_TANGAN_SALAH");
            log.warn("Webhook dengan tanda tangan salah untuk {}", n.orderId());
            return ResponseEntity.status(401).body("Tanda tangan tidak valid");
        }

        String outcome;
        int status = 200;
        switch (n.transactionStatus() == null ? "" : n.transactionStatus()) {
            case "settlement" -> {
                long amount;
                Instant settledAt;
                try {
                    amount = PaymentSignature.parseGrossAmount(n.grossAmount());
                    settledAt = PaymentSignature.parseTime(n.settlementTime());
                } catch (IllegalArgumentException | DateTimeException e) {
                    record(n.orderId(), body, true, "DATA_TIDAK_LENGKAP");
                    return ResponseEntity.badRequest().body("gross_amount atau settlement_time tidak valid");
                }
                var result = topups.settle(n.orderId(), amount, settledAt, Topup.SettledVia.WEBHOOK);
                outcome = result.name();
                // Order yang tidak dikenal dijawab 404 supaya gateway mencatatnya sebagai gagal kirim.
                // Nominal beda tetap 200: mengulang tidak akan mengubah hasilnya, dan rekonsiliasi akan menandainya.
                if (result == TopupService.SettleResult.ORDER_TIDAK_DIKENAL) status = 404;
            }
            case "cancel", "expire", "deny" -> {
                topups.markFailed(n.orderId());
                outcome = "DITANDAI_GAGAL";
            }
            default -> outcome = "DIABAIKAN_" + n.transactionStatus();
        }
        record(n.orderId(), body, true, outcome);
        return ResponseEntity.status(status).body(outcome);
    }

    /** Dicatat di luar transaksi pembukuan, supaya percobaan yang ditolak pun tetap terekam. */
    private void record(String orderId, String payload, boolean signatureValid, String outcome) {
        jdbc.sql("INSERT INTO webhook_events (order_id, payload, signature_valid, outcome) VALUES (:order, :payload, :valid, :outcome)")
                .param("order", orderId)
                .param("payload", payload.length() > 4000 ? payload.substring(0, 4000) : payload)
                .param("valid", signatureValid)
                .param("outcome", outcome)
                .update();
    }
}
