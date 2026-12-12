package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.portofolio.ledger.common.PaymentSignature;
import id.portofolio.ledger.gateway.GatewaySimulator;
import id.portofolio.ledger.topup.Topup;
import id.portofolio.ledger.user.AppUser;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** Alur top-up lengkap lewat HTTP: aplikasi → gateway simulasi → webhook kembali ke aplikasi. */
class TopupWebhookIT extends IntegrationTest {

    private Topup topup(String orderId) {
        return topupRepository.find(orderId).orElseThrow();
    }

    private ResponseEntity<String> postWebhook(Map<String, Object> body) {
        return RestClient.create()
                .post()
                .uri(baseUrl() + "/api/webhooks/payment")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(s -> true, (req, res) -> {})
                .toEntity(String.class);
    }

    private List<String> outcomes(String orderId) {
        return jdbc.sql("SELECT outcome FROM webhook_events WHERE order_id = :o ORDER BY id").param("o", orderId).query(String.class).list();
    }

    @Test
    void bayarNormalMenambahSaldoLewatWebhook() {
        AppUser user = newUser("Topup Normal");
        var started = topups.start(user.id(), 150_000);
        assertThat(started.paymentUrl()).endsWith("/gateway-simulasi/bayar/" + started.orderId());
        assertThat(balance(user)).isZero();

        gateway.pay(started.orderId(), GatewaySimulator.Scenario.NORMAL);

        assertThat(topup(started.orderId()).status()).isEqualTo(Topup.Status.BERHASIL);
        assertThat(topup(started.orderId()).settledVia()).isEqualTo(Topup.SettledVia.WEBHOOK);
        assertThat(balance(user)).isEqualTo(150_000);
        assertThat(outcomes(started.orderId())).containsExactly("DIBUKUKAN");
    }

    @Test
    void webhookDobelSerentakHanyaDibukukanSekali() {
        AppUser user = newUser("Topup Dobel");
        var started = topups.start(user.id(), 80_000);

        gateway.pay(started.orderId(), GatewaySimulator.Scenario.WEBHOOK_DOBEL);

        assertThat(balance(user)).isEqualTo(80_000);
        assertThat(outcomes(started.orderId())).containsExactlyInAnyOrder("DIBUKUKAN", "SUDAH_DIBUKUKAN");
    }

    @Test
    void webhookPalsuDitolak() {
        AppUser user = newUser("Topup Palsu");
        var started = topups.start(user.id(), 50_000);
        var charge = gateway.find(started.orderId()).orElseThrow();
        // Penyerang tahu format notifikasi, tapi tidak tahu server key.
        var forged = new HashMap<>(gateway.notificationFor(new GatewaySimulator.Charge(
                charge.orderId(), charge.transactionId(), charge.amount(), "settlement", charge.createdAt(), charge.createdAt())));
        forged.put("signature_key", PaymentSignature.sign(charge.orderId(), "200", "50000.00", "tebakan-server-key"));

        var response = postWebhook(forged);

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(balance(user)).isZero();
        assertThat(topup(started.orderId()).status()).isEqualTo(Topup.Status.MENUNGGU);
        assertThat(outcomes(started.orderId())).containsExactly("TANDA_TANGAN_SALAH");
    }

    @Test
    void nominalYangBedaDariTagihanTidakDibukukan() {
        AppUser user = newUser("Topup Nominal");
        var started = topups.start(user.id(), 50_000);
        var charge = gateway.find(started.orderId()).orElseThrow();
        // Tanda tangan valid, tapi nominalnya tidak sama dengan tagihan yang kita buat.
        var odd = gateway.notificationFor(new GatewaySimulator.Charge(
                charge.orderId(), charge.transactionId(), 5_000_000, "settlement", charge.createdAt(), charge.createdAt()));

        var response = postWebhook(odd);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo("NOMINAL_BEDA");
        assertThat(balance(user)).isZero();
    }

    @Test
    void orderYangTidakDikenalDijawab404() {
        var unknown = gateway.notificationFor(new GatewaySimulator.Charge(
                "TOPUP-tidak-ada", UUID.randomUUID(), 10_000, "settlement", Instant.now(), Instant.now()));
        assertThat(postWebhook(unknown).getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void webhookHilangDitutupDenganCekStatus() {
        AppUser user = newUser("Topup Hilang");
        var started = topups.start(user.id(), 120_000);

        gateway.pay(started.orderId(), GatewaySimulator.Scenario.WEBHOOK_HILANG);
        assertThat(balance(user)).isZero();

        Topup after = topups.refresh(started.orderId());

        assertThat(after.status()).isEqualTo(Topup.Status.BERHASIL);
        assertThat(after.settledVia()).isEqualTo(Topup.SettledVia.CEK_STATUS);
        assertThat(balance(user)).isEqualTo(120_000);
        // Cek status kedua kali tidak menambah apa pun.
        topups.refresh(started.orderId());
        assertThat(balance(user)).isEqualTo(120_000);
    }

    @Test
    void pembayaranBatalMenandaiTopupGagal() {
        AppUser user = newUser("Topup Batal");
        var started = topups.start(user.id(), 60_000);

        gateway.cancel(started.orderId());

        assertThat(topup(started.orderId()).status()).isEqualTo(Topup.Status.GAGAL);
        assertThat(balance(user)).isZero();
    }

    @Test
    void nominalTopupDiLuarBatasDitolakSebelumKeGateway() {
        AppUser user = newUser("Topup Kecil");
        assertThatThrownBy(() -> topups.start(user.id(), 5_000))
                .hasMessageContaining("antara");
        assertThat(topups.recent(user.id(), 10)).isEmpty();
    }
}
