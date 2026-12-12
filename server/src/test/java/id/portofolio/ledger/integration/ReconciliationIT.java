package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.config.ClockConfig;
import id.portofolio.ledger.reconciliation.Reconciler;
import id.portofolio.ledger.reconciliation.ReconciliationRepository;
import id.portofolio.ledger.reconciliation.ReconciliationService;
import id.portofolio.ledger.topup.Topup;
import id.portofolio.ledger.user.AppUser;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** Setiap test memakai tanggal sendiri di masa lalu, supaya data test lain tidak ikut terhitung. */
class ReconciliationIT extends IntegrationTest {

    @Autowired
    ReconciliationService reconciliation;

    @Autowired
    ReconciliationRepository runs;

    @Autowired
    TransactionTemplate tx;

    private static Instant at(LocalDate date, int hour, int minute, int second) {
        return date.atTime(LocalTime.of(hour, minute, second)).atZone(ClockConfig.ZONE).toInstant();
    }

    private String pendingTopup(AppUser user, long amount, Instant createdAt) {
        String orderId = "TOPUP-" + UUID.randomUUID();
        topupRepository.insert(orderId, user.id(), amount, createdAt);
        return orderId;
    }

    private ReconciliationRepository.Run run(LocalDate date) {
        long id = reconciliation.run(date, ReconciliationService.Trigger.MANUAL).orElseThrow();
        return runs.find(id).orElseThrow();
    }

    @Test
    void webhookYangHilangDibukukanOlehRekonsiliasi() {
        LocalDate date = LocalDate.of(2025, 3, 10);
        AppUser user = newUser("Rekon Hilang");
        String orderId = pendingTopup(user, 200_000, at(date, 21, 29, 0));
        gateway.seedSettled(orderId, 200_000, at(date, 21, 30, 0));

        var first = run(date);

        assertThat(first.autoFixed()).isEqualTo(1);
        assertThat(first.needsReview()).isZero();
        assertThat(first.invariantsOk()).isTrue();
        assertThat(runs.items(first.id())).singleElement().satisfies(item -> {
            assertThat(item.kind()).isEqualTo(Reconciler.Kind.TIDAK_ADA_DI_BUKU);
            assertThat(item.autoFixed()).isTrue();
        });
        Topup topup = topupRepository.find(orderId).orElseThrow();
        assertThat(topup.settledVia()).isEqualTo(Topup.SettledVia.REKONSILIASI);
        assertThat(topup.settledAt()).isEqualTo(at(date, 21, 30, 0));
        assertThat(balance(user)).isEqualTo(200_000);

        // Dijalankan ulang: sekarang cocok, dan saldo tidak bertambah lagi.
        var second = run(date);
        assertThat(second.matched()).isEqualTo(1);
        assertThat(second.autoFixed()).isZero();
        assertThat(balance(user)).isEqualTo(200_000);
    }

    @Test
    void topupYangTidakDilaporkanGatewayDitandaiUntukDicek() {
        LocalDate date = LocalDate.of(2025, 3, 11);
        AppUser user = newUser("Rekon Tanpa Gateway");
        String orderId = pendingTopup(user, 75_000, at(date, 9, 0, 0));
        // Dibukukan di buku besar tanpa ada catatan lunas di gateway (misalnya webhook palsu yang lolos).
        topups.settle(orderId, 75_000, at(date, 9, 1, 0), Topup.SettledVia.WEBHOOK);

        var result = run(date);

        assertThat(result.needsReview()).isEqualTo(1);
        assertThat(result.autoFixed()).isZero();
        assertThat(runs.items(result.id())).singleElement().satisfies(item -> {
            assertThat(item.kind()).isEqualTo(Reconciler.Kind.TIDAK_ADA_DI_GATEWAY);
            assertThat(item.ledgerAmount()).isEqualTo(75_000);
            assertThat(item.autoFixed()).isFalse();
        });
    }

    @Test
    void nominalBedaTidakDiperbaikiOtomatis() {
        LocalDate date = LocalDate.of(2025, 3, 12);
        AppUser user = newUser("Rekon Nominal");
        String orderId = pendingTopup(user, 90_000, at(date, 10, 0, 0));
        topups.settle(orderId, 90_000, at(date, 10, 1, 0), Topup.SettledVia.WEBHOOK);
        gateway.seedSettled(orderId, 100_000, at(date, 10, 1, 0));

        var result = run(date);

        assertThat(result.needsReview()).isEqualTo(1);
        assertThat(runs.items(result.id())).singleElement()
                .satisfies(item -> assertThat(item.kind()).isEqualTo(Reconciler.Kind.NOMINAL_BEDA));
        assertThat(balance(user)).isEqualTo(90_000);
    }

    @Test
    void pembayaranMenjelangTengahMalamMasukTanggalMenurutGateway() {
        LocalDate date = LocalDate.of(2025, 3, 13);
        AppUser user = newUser("Rekon Tengah Malam");
        String orderId = pendingTopup(user, 40_000, at(date, 23, 59, 0));
        // Lunas 23.59.50 WIB; webhook baru diproses lewat tengah malam. Yang dipakai tetap waktu dari gateway.
        gateway.seedSettled(orderId, 40_000, at(date, 23, 59, 50));
        topups.settle(orderId, 40_000, at(date, 23, 59, 50), Topup.SettledVia.WEBHOOK);

        assertThat(run(date).clean()).isTrue();
        assertThat(run(date).matched()).isEqualTo(1);
        assertThat(run(date.plusDays(1)).matched()).isZero();
        assertThat(run(date.plusDays(1)).clean()).isTrue();
    }

    @Test
    void rekonsiliasiKeduaDilewatiSelamaYangPertamaBerjalan() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // Menahan kunci advisory yang sama di transaksi lain, seolah rekonsiliasi terjadwal sedang berjalan.
        var holder = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('rekonsiliasi-harian'))").query().singleRow();
            locked.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        locked.await();

        var skipped = reconciliation.run(LocalDate.of(2025, 3, 14), ReconciliationService.Trigger.MANUAL);
        release.countDown();
        holder.get();

        assertThat(skipped).isEmpty();
        assertThat(reconciliation.run(LocalDate.of(2025, 3, 14), ReconciliationService.Trigger.MANUAL)).isPresent();
    }
}
