package id.portofolio.ledger.gateway;

import id.portofolio.ledger.common.PaymentSignature;
import id.portofolio.ledger.config.AppProperties;
import id.portofolio.ledger.config.ClockConfig;
import id.portofolio.ledger.config.ServerUrl;
import java.net.http.HttpClient;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Tiruan payment gateway: menyimpan tagihan di skema {@code gateway_sim} dan mengirim notifikasi
 * ke aplikasi lewat HTTP. Bisa diminta "gagal kirim" atau "kirim dua kali" untuk menguji ketahanan aplikasi.
 */
@Service
public class GatewaySimulator {

    private static final Logger log = LoggerFactory.getLogger(GatewaySimulator.class);

    private final JdbcClient jdbc;
    private final Clock clock;
    private final ServerUrl serverUrl;
    private final String serverKey;
    private final RestClient http;

    public GatewaySimulator(JdbcClient jdbc, Clock clock, ServerUrl serverUrl, AppProperties props) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.serverUrl = serverUrl;
        this.serverKey = props.gateway().serverKey();
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    public record Charge(String orderId, UUID transactionId, long amount, String status, Instant createdAt, Instant settledAt) {

        String statusCode() {
            return switch (status) {
                case "settlement" -> "200";
                case "pending" -> "201";
                default -> "202";
            };
        }
    }

    public enum Scenario {
        /** Notifikasi terkirim sekali, seperti biasa. */
        NORMAL,
        /** Pembayaran lunas, tapi notifikasi tidak pernah sampai ke aplikasi. */
        WEBHOOK_HILANG,
        /** Notifikasi yang sama terkirim dua kali bersamaan. */
        WEBHOOK_DOBEL
    }

    public Charge create(String orderId, long amount) {
        jdbc.sql("""
                        INSERT INTO gateway_sim.charges (order_id, transaction_id, amount, status, created_at)
                        VALUES (:order, :tx, :amount, 'pending', :at)
                        ON CONFLICT (order_id) DO NOTHING""")
                .param("order", orderId)
                .param("tx", UUID.randomUUID())
                .param("amount", amount)
                .param("at", Timestamp.from(clock.instant()))
                .update();
        return find(orderId).orElseThrow();
    }

    public Optional<Charge> find(String orderId) {
        return jdbc.sql("SELECT * FROM gateway_sim.charges WHERE order_id = :order")
                .param("order", orderId)
                .query(GatewaySimulator::map)
                .optional();
    }

    /** Pembayaran lunas pada tanggal itu menurut jam WIB. Bahan rekonsiliasi harian di sisi aplikasi. */
    public List<Charge> settledOn(LocalDate date) {
        Instant from = date.atStartOfDay(ClockConfig.ZONE).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(ClockConfig.ZONE).toInstant();
        return jdbc.sql("""
                        SELECT * FROM gateway_sim.charges
                         WHERE status = 'settlement' AND settled_at >= :from AND settled_at < :to
                         ORDER BY settled_at""")
                .param("from", Timestamp.from(from))
                .param("to", Timestamp.from(to))
                .query(GatewaySimulator::map)
                .list();
    }

    /** @return false kalau tagihan tidak ada atau sudah tidak menunggu pembayaran */
    public boolean pay(String orderId, Scenario scenario) {
        Instant now = clock.instant();
        int updated = jdbc.sql("UPDATE gateway_sim.charges SET status = 'settlement', settled_at = :at WHERE order_id = :order AND status = 'pending'")
                .param("at", Timestamp.from(now))
                .param("order", orderId)
                .update();
        if (updated == 0) return false;
        Charge charge = find(orderId).orElseThrow();
        switch (scenario) {
            case NORMAL -> deliver(charge);
            case WEBHOOK_HILANG -> recordDelivery(orderId, null, "Tidak dikirim (simulasi gangguan jaringan)");
            case WEBHOOK_DOBEL -> {
                try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                    var first = CompletableFuture.runAsync(() -> deliver(charge), pool);
                    var second = CompletableFuture.runAsync(() -> deliver(charge), pool);
                    CompletableFuture.allOf(first, second).join();
                }
            }
        }
        return true;
    }

    public boolean cancel(String orderId) {
        int updated = jdbc.sql("UPDATE gateway_sim.charges SET status = 'cancel' WHERE order_id = :order AND status = 'pending'")
                .param("order", orderId)
                .update();
        if (updated == 1) deliver(find(orderId).orElseThrow());
        return updated == 1;
    }

    /**
     * Dipakai data demo untuk menyiapkan riwayat: tagihan yang sudah lunas di masa lalu.
     * Di dunia nyata catatan ini memang sudah ada di sisi gateway.
     */
    public void seedSettled(String orderId, long amount, Instant settledAt) {
        jdbc.sql("""
                        INSERT INTO gateway_sim.charges (order_id, transaction_id, amount, status, created_at, settled_at)
                        VALUES (:order, :tx, :amount, 'settlement', :created, :settled)""")
                .param("order", orderId)
                .param("tx", UUID.randomUUID())
                .param("amount", amount)
                .param("created", Timestamp.from(settledAt.minusSeconds(90)))
                .param("settled", Timestamp.from(settledAt))
                .update();
    }

    public Map<String, Object> notificationFor(Charge c) {
        String gross = PaymentSignature.grossAmount(c.amount());
        var body = new LinkedHashMap<String, Object>();
        body.put("transaction_time", PaymentSignature.formatTime(c.createdAt()));
        body.put("transaction_status", c.status());
        body.put("transaction_id", c.transactionId().toString());
        body.put("status_code", c.statusCode());
        body.put("signature_key", PaymentSignature.sign(c.orderId(), c.statusCode(), gross, serverKey));
        if (c.settledAt() != null) body.put("settlement_time", PaymentSignature.formatTime(c.settledAt()));
        body.put("payment_type", "bank_transfer");
        body.put("order_id", c.orderId());
        body.put("gross_amount", gross);
        body.put("currency", "IDR");
        return body;
    }

    private void deliver(Charge charge) {
        String url = serverUrl.get() + "/api/webhooks/payment";
        try {
            var response = http.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(notificationFor(charge))
                    .retrieve()
                    .toBodilessEntity();
            recordDelivery(charge.orderId(), response.getStatusCode().value(), "Terkirim");
        } catch (RestClientResponseException e) {
            recordDelivery(charge.orderId(), e.getStatusCode().value(), "Ditolak aplikasi");
        } catch (RuntimeException e) {
            log.warn("Notifikasi {} gagal dikirim", charge.orderId(), e);
            recordDelivery(charge.orderId(), null, "Gagal terhubung");
        }
    }

    private void recordDelivery(String orderId, Integer httpStatus, String note) {
        jdbc.sql("INSERT INTO gateway_sim.deliveries (order_id, http_status, note) VALUES (:order, :status, :note)")
                .param("order", orderId)
                .param("status", httpStatus)
                .param("note", note)
                .update();
    }

    static Charge map(ResultSet rs, int row) throws SQLException {
        Timestamp settled = rs.getTimestamp("settled_at");
        return new Charge(
                rs.getString("order_id"),
                rs.getObject("transaction_id", UUID.class),
                rs.getLong("amount"),
                rs.getString("status"),
                rs.getTimestamp("created_at").toInstant(),
                settled == null ? null : settled.toInstant());
    }
}
