package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.api.ApiTokenService;
import id.portofolio.ledger.gateway.GatewaySimulator;
import id.portofolio.ledger.user.AppUser;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.json.JsonMapper;

class WalletApiIT extends IntegrationTest {

    @Autowired
    ApiTokenService tokens;

    @Autowired
    JsonMapper json;

    private ApiClient api;

    @BeforeEach
    void client() {
        api = new ApiClient(baseUrl(), json);
    }

    private ApiClient.Response transfer(String token, String key, Map<String, Object> body) {
        return api.send(HttpMethod.POST, "/api/v1/transfers", token, body, key == null ? Map.of() : Map.of("Idempotency-Key", key));
    }

    @Test
    void tanpaTokenAtauTokenDicabutDitolak() {
        AppUser user = newUser("Api Token");
        String token = tokens.create(user.id(), "uji");

        assertThat(api.get("/api/v1/balance", null).status()).isEqualTo(401);
        assertThat(api.get("/api/v1/balance", "ldk_salah").status()).isEqualTo(401);
        assertThat(api.get("/api/v1/balance", token).status()).isEqualTo(200);

        tokens.revoke(user.id(), tokens.active(user.id()).getFirst().id());
        var revoked = api.get("/api/v1/balance", token);
        assertThat(revoked.status()).isEqualTo(401);
        assertThat(revoked.headers().getContentType().toString()).startsWith("application/problem+json");
        assertThat(revoked.body().get("code").asString()).isEqualTo("unauthorized");
    }

    @Test
    void saldoDanTransferDenganIdempotencyKey() {
        AppUser a = newUser("Api Pengirim");
        AppUser b = newUser("Api Penerima");
        fund(a, 100_000);
        String token = tokens.create(a.id(), "uji");

        assertThat(api.get("/api/v1/balance", token).body().get("balance").asLong()).isEqualTo(100_000);

        var payload = Map.<String, Object>of("recipient_email", b.email(), "amount", 25_000, "note", "Kopi");
        var noKey = transfer(token, null, payload);
        assertThat(noKey.status()).isEqualTo(400);
        assertThat(noKey.body().get("code").asString()).isEqualTo("invalid_idempotency_key");

        var first = transfer(token, "api-kunci-0001", payload);
        var again = transfer(token, "api-kunci-0001", payload);

        assertThat(first.status()).isEqualTo(201);
        assertThat(first.headers().getFirst("Idempotent-Replayed")).isNull();
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.headers().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(again.body().get("id").asString()).isEqualTo(first.body().get("id").asString());
        assertThat(first.body().get("balance_after").asLong()).isEqualTo(75_000);
        assertThat(first.body().get("recipient_email").asString()).isEqualTo(b.email());
        assertThat(balance(a)).isEqualTo(75_000);
    }

    @Test
    void saldoKurangDijawabProblemJson() {
        AppUser a = newUser("Api Kurang");
        AppUser b = newUser("Api Kurang B");
        String token = tokens.create(a.id(), "uji");

        var response = transfer(token, "api-kurang-0001", Map.of("recipient_email", b.email(), "amount", 5_000));

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.body().get("code").asString()).isEqualTo("insufficient_balance");
        assertThat(response.body().get("detail").asString()).contains("Saldo tidak cukup");
    }

    @Test
    void riwayatMemakaiCursor() {
        AppUser a = newUser("Api Riwayat");
        AppUser b = newUser("Api Riwayat B");
        fund(a, 100_000);
        String token = tokens.create(a.id(), "uji");
        for (int i = 1; i <= 4; i++) {
            transfer(token, "api-riwayat-000" + i, Map.of("recipient_email", b.email(), "amount", 1_000 * i));
        }

        var page1 = api.get("/api/v1/transactions?limit=3", token).body();
        assertThat(page1.get("data")).hasSize(3);
        assertThat(page1.get("data").get(0).get("amount").asLong()).isEqualTo(-4_000);
        long cursor = page1.get("next_cursor").asLong();

        var page2 = api.get("/api/v1/transactions?limit=3&before=" + cursor, token).body();
        assertThat(page2.get("data")).hasSize(2);
        assertThat(page2.get("data").get(1).get("type").asString()).isEqualTo("topup");
        assertThat(page2.get("next_cursor").isNull()).isTrue();

        assertThat(api.get("/api/v1/transactions?direction=in", token).body().get("data")).hasSize(1);
    }

    @Test
    void ringkasanBerandaDalamSatuPanggilan() {
        AppUser a = newUser("Api Ringkasan");
        AppUser b = newUser("Api Ringkasan B");
        fund(a, 80_000);
        String token = tokens.create(a.id(), "uji");
        transfer(token, "api-ringkasan-01", Map.of("recipient_email", b.email(), "amount", 30_000));

        var summary = api.get("/api/v1/summary", token).body();

        assertThat(summary.get("balance").asLong()).isEqualTo(50_000);
        assertThat(summary.get("max_balance").asLong()).isEqualTo(20_000_000);
        assertThat(summary.get("this_month").get("incoming").asLong()).isEqualTo(80_000);
        assertThat(summary.get("this_month").get("outgoing").asLong()).isEqualTo(30_000);
        assertThat(summary.get("recent")).hasSize(2);
        assertThat(summary.get("pending_topups")).isEmpty();
    }

    @Test
    void detailTransaksiMenampilkanJurnalSeimbangDariSudutPandangPengguna() {
        AppUser a = newUser("Api Detail");
        AppUser b = newUser("Api Detail B");
        fund(a, 40_000);
        String tokenA = tokens.create(a.id(), "uji");
        String id = transfer(tokenA, "api-detail-0001", Map.of("recipient_email", b.email(), "amount", 15_000, "note", "Buku"))
                .body().get("id").asString();

        var mine = api.get("/api/v1/transactions/" + id, tokenA).body();
        assertThat(mine.get("amount").asLong()).isEqualTo(-15_000);
        assertThat(mine.get("description").asString()).isEqualTo("Buku");
        assertThat(mine.get("total_debit").asLong()).isEqualTo(15_000);
        assertThat(mine.get("total_credit").asLong()).isEqualTo(15_000);
        assertThat(mine.get("entries")).hasSize(2);

        var theirs = api.get("/api/v1/transactions/" + id, tokens.create(b.id(), "uji")).body();
        assertThat(theirs.get("amount").asLong()).isEqualTo(15_000);
    }

    @Test
    void detailTransaksiOrangLainDijawab404() {
        AppUser a = newUser("Rahasia A");
        AppUser b = newUser("Rahasia B");
        AppUser intruder = newUser("Pengintip");
        fund(a, 20_000);
        String id = transfer(tokens.create(a.id(), "uji"), "api-rahasia-001", Map.of("recipient_email", b.email(), "amount", 5_000))
                .body().get("id").asString();

        var response = api.get("/api/v1/transactions/" + id, tokens.create(intruder.id(), "uji"));

        // 404, bukan 403: orang lain tidak perlu tahu transaksi itu ada.
        assertThat(response.status()).isEqualTo(404);
        assertThat(response.body().get("code").asString()).isEqualTo("transaction_not_found");
    }

    @Test
    void penerimaDiperiksaSebelumTransfer() {
        AppUser a = newUser("Api Cek");
        AppUser b = newUser("Api Cek Penerima");
        String token = tokens.create(a.id(), "uji");

        var found = api.get("/api/v1/recipients?email=" + b.email().toUpperCase(), token);
        assertThat(found.status()).isEqualTo(200);
        assertThat(found.body().get("name").asString()).isEqualTo("Api Cek Penerima");

        assertThat(api.get("/api/v1/recipients?email=tidak.ada@test.local", token).body().get("code").asString())
                .isEqualTo("recipient_not_found");
        assertThat(api.get("/api/v1/recipients?email=" + a.email(), token).body().get("code").asString())
                .isEqualTo("self_transfer");
    }

    @Test
    void topupLewatApiLaluCekStatusSaatWebhookHilang() {
        AppUser a = newUser("Api Topup");
        String token = tokens.create(a.id(), "uji");

        var started = api.post("/api/v1/topups", token, Map.of("amount", 50_000));
        assertThat(started.status()).isEqualTo(201);
        String orderId = started.body().get("order_id").asString();
        assertThat(started.body().get("payment_url").asString()).endsWith("/gateway-simulasi/bayar/" + orderId);

        gateway.pay(orderId, GatewaySimulator.Scenario.WEBHOOK_HILANG);
        assertThat(api.get("/api/v1/topups/" + orderId, token).body().get("status").asString()).isEqualTo("pending");
        assertThat(api.get("/api/v1/summary", token).body().get("pending_topups")).hasSize(1);

        var checked = api.post("/api/v1/topups/" + orderId + "/check", token, null).body();
        assertThat(checked.get("status").asString()).isEqualTo("paid");
        assertThat(checked.get("settled_via").asString()).isEqualTo("status_check");
        assertThat(checked.get("transaction_id").isNull()).isFalse();
        assertThat(balance(a)).isEqualTo(50_000);
    }

    @Test
    void topupOrangLainTidakTerlihat() {
        AppUser a = newUser("Api Topup Milik");
        AppUser intruder = newUser("Api Topup Intip");
        String orderId = api.post("/api/v1/topups", tokens.create(a.id(), "uji"), Map.of("amount", 20_000))
                .body().get("order_id").asString();

        var response = api.get("/api/v1/topups/" + orderId, tokens.create(intruder.id(), "uji"));

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.body().get("code").asString()).isEqualTo("topup_not_found");
    }
}
