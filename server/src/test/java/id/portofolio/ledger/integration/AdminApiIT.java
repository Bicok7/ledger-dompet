package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.api.ApiTokenService;
import id.portofolio.ledger.config.ClockConfig;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.User;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

class AdminApiIT extends IntegrationTest {

    @Autowired
    ApiTokenService tokens;

    @Autowired
    JsonMapper json;

    private ApiClient api;
    private String admin;

    @BeforeEach
    void setUp() {
        api = new ApiClient(baseUrl(), json);
        AppUser user = users.register("Admin Api", "admin.api." + System.nanoTime() + "@test.local", "kata-sandi-panjang", User.Role.ADMIN);
        admin = tokens.startSession(user.id()).token();
    }

    @Test
    void bukuBesarMenampilkanTotalDanInvarian() {
        fund(newUser("Admin Lihat"), 30_000);

        var ledger = api.get("/api/v1/admin/ledger", admin).body();

        assertThat(ledger.get("violations")).isEmpty();
        assertThat(ledger.get("totals").get("debit").asLong()).isEqualTo(ledger.get("totals").get("credit").asLong());
        assertThat(ledger.get("totals").get("wallet_sum").asLong()).isEqualTo(ledger.get("totals").get("gateway_cash").asLong());
        assertThat(ledger.get("accounts").get(0).get("code").asString()).isEqualTo("kas:gateway");
    }

    @Test
    void rekonsiliasiManualMembukukanWebhookYangHilang() {
        LocalDate date = LocalDate.of(2025, 4, 2);
        AppUser user = newUser("Admin Rekon");
        String orderId = "TOPUP-" + UUID.randomUUID();
        var paidAt = date.atTime(LocalTime.of(10, 0)).atZone(ClockConfig.ZONE).toInstant();
        topupRepository.insert(orderId, user.id(), 75_000, paidAt);
        gateway.seedSettled(orderId, 75_000, paidAt);

        var started = api.post("/api/v1/admin/reconciliations", admin, Map.of("date", date.toString()));
        assertThat(started.status()).isEqualTo(201);

        var detail = api.get("/api/v1/admin/reconciliations/" + started.body().get("id").asLong(), admin).body();
        assertThat(detail.get("run").get("auto_fixed").asInt()).isEqualTo(1);
        assertThat(detail.get("items").get(0).get("order_id").asString()).isEqualTo(orderId);
        assertThat(balance(user)).isEqualTo(75_000);
        assertThat(api.get("/api/v1/admin/reconciliations", admin).body().get("runs")).isNotEmpty();
    }

    @Test
    void tanggalMasaDepanDitolak() {
        var response = api.post("/api/v1/admin/reconciliations", admin, Map.of("date", LocalDate.now(ClockConfig.ZONE).plusDays(1).toString()));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body().get("errors").get("date").asString()).contains("masa depan");
    }
}
