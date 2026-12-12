package id.portofolio.ledger.topup;

import com.fasterxml.jackson.annotation.JsonProperty;
import id.portofolio.ledger.common.PaymentSignature;
import id.portofolio.ledger.config.AppProperties;
import id.portofolio.ledger.config.ServerUrl;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Klien HTTP ke payment gateway. Aplikasi hanya mengenal gateway lewat kelas ini,
 * jadi mengganti simulator dengan sandbox sungguhan cukup mengubah URL dan server key.
 */
@Component
public class GatewayClient {

    private final RestClient http;
    private final ServerUrl serverUrl;
    private final String configuredUrl;
    private final String authorization;

    public GatewayClient(AppProperties props, ServerUrl serverUrl) {
        this.serverUrl = serverUrl;
        this.configuredUrl = props.gateway().url() == null ? "" : props.gateway().url();
        this.authorization = "Basic " + Base64.getEncoder()
                .encodeToString((props.gateway().serverKey() + ":").getBytes(StandardCharsets.UTF_8));
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    record ChargeRequest(@JsonProperty("order_id") String orderId, @JsonProperty("gross_amount") String grossAmount) {}

    record ChargeResponse(@JsonProperty("order_id") String orderId, @JsonProperty("redirect_url") String redirectUrl) {}

    record StatusResponse(
            @JsonProperty("order_id") String orderId,
            @JsonProperty("transaction_status") String transactionStatus,
            @JsonProperty("gross_amount") String grossAmount,
            @JsonProperty("settlement_time") String settlementTime) {}

    record SettlementResponse(@JsonProperty("transactions") List<SettlementRow> transactions) {}

    record SettlementRow(
            @JsonProperty("order_id") String orderId,
            @JsonProperty("gross_amount") String grossAmount,
            @JsonProperty("settlement_time") String settlementTime) {}

    public record Status(String orderId, String transactionStatus, long amount, Instant settledAt) {}

    public record Settlement(String orderId, long amount, Instant settledAt) {}

    /** @return URL halaman pembayaran untuk dibuka pengguna */
    public String createCharge(String orderId, long amount) {
        var response = http.post()
                .uri(base() + "/api/charge")
                .header("Authorization", authorization)
                .body(new ChargeRequest(orderId, PaymentSignature.grossAmount(amount)))
                .retrieve()
                .body(ChargeResponse.class);
        return response.redirectUrl();
    }

    public Optional<Status> status(String orderId) {
        try {
            var r = http.get()
                    .uri(base() + "/api/status/{orderId}", orderId)
                    .header("Authorization", authorization)
                    .retrieve()
                    .body(StatusResponse.class);
            return Optional.of(new Status(
                    r.orderId(),
                    r.transactionStatus(),
                    PaymentSignature.parseGrossAmount(r.grossAmount()),
                    r.settlementTime() == null ? null : PaymentSignature.parseTime(r.settlementTime())));
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) return Optional.empty();
            throw e;
        }
    }

    /** Daftar pembayaran yang lunas pada tanggal itu (WIB), menurut catatan gateway. */
    public List<Settlement> settlements(LocalDate date) {
        var r = http.get()
                .uri(base() + "/api/settlement?date={date}", date)
                .header("Authorization", authorization)
                .retrieve()
                .body(SettlementResponse.class);
        return r.transactions().stream()
                .map(t -> new Settlement(t.orderId(), PaymentSignature.parseGrossAmount(t.grossAmount()), PaymentSignature.parseTime(t.settlementTime())))
                .toList();
    }

    private String base() {
        return configuredUrl.isBlank() ? serverUrl.get() + "/gateway-simulasi" : configuredUrl;
    }
}
