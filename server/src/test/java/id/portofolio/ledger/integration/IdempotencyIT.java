package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.transfer.TransferService;
import id.portofolio.ledger.transfer.TransferService.Outcome;
import id.portofolio.ledger.user.AppUser;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class IdempotencyIT extends IntegrationTest {

    @Autowired
    TransferService transfers;

    private long transferJournals(AppUser sender) {
        return jdbc.sql("SELECT count(*) FROM journals WHERE kind = 'TRANSFER' AND created_by = :u")
                .param("u", sender.id())
                .query(Long.class)
                .single();
    }

    @Test
    void permintaanUlangDenganKeySamaMengembalikanHasilPertama() {
        AppUser a = newUser("Ulang A");
        AppUser b = newUser("Ulang B");
        fund(a, 100_000);
        var command = new TransferService.Command(b.email(), 25_000, "Kopi");

        var first = transfers.transfer(a.id(), "kunci-ulang-001", command);
        var second = transfers.transfer(a.id(), "kunci-ulang-001", command);

        assertThat(first).isInstanceOf(Outcome.Done.class);
        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(((Outcome.Done) second).receipt()).isEqualTo(((Outcome.Done) first).receipt());
        assertThat(transferJournals(a)).isEqualTo(1);
        assertThat(balance(a)).isEqualTo(75_000);
    }

    @Test
    void duaPuluhPermintaanSerentakDenganKeySamaHanyaSatuTransfer() throws Exception {
        AppUser a = newUser("Serentak A");
        AppUser b = newUser("Serentak B");
        fund(a, 100_000);
        var command = new TransferService.Command(b.email(), 10_000, "Klik ganda");

        CountDownLatch gate = new CountDownLatch(1);
        List<Future<Outcome>> futures = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(20)) {
            for (int i = 0; i < 20; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    return transfers.transfer(a.id(), "kunci-serentak-001", command);
                }));
            }
            gate.countDown();
        }
        List<Outcome> results = new ArrayList<>();
        for (var f : futures) results.add(f.get());

        assertThat(results).allMatch(r -> r instanceof Outcome.Done);
        assertThat(results.stream().map(r -> ((Outcome.Done) r).receipt().id()).distinct()).hasSize(1);
        assertThat(results).filteredOn(Outcome::replayed).hasSize(19);
        assertThat(transferJournals(a)).isEqualTo(1);
        assertThat(balance(a)).isEqualTo(90_000);
        assertThat(balance(b)).isEqualTo(10_000);
    }

    @Test
    void keySamaDenganIsiBerbedaDitolak() {
        AppUser a = newUser("Beda Isi A");
        AppUser b = newUser("Beda Isi B");
        fund(a, 100_000);
        transfers.transfer(a.id(), "kunci-beda-001", new TransferService.Command(b.email(), 10_000, ""));

        assertThatThrownBy(() -> transfers.transfer(a.id(), "kunci-beda-001", new TransferService.Command(b.email(), 99_000, "")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo("idempotency_key_reused"));
        assertThat(balance(a)).isEqualTo(90_000);
    }

    @Test
    void penolakanJugaDisimpanDanDiulangApaAdanya() {
        AppUser a = newUser("Tolak Ulang A");
        AppUser b = newUser("Tolak Ulang B");
        fund(a, 5_000);
        var command = new TransferService.Command(b.email(), 10_000, "");

        var first = transfers.transfer(a.id(), "kunci-tolak-001", command);
        fund(a, 50_000);
        var retry = transfers.transfer(a.id(), "kunci-tolak-001", command);

        // Walau saldo sudah cukup, key yang sama tetap memberi jawaban pertama. Klien harus memakai key baru.
        assertThat(first).isInstanceOf(Outcome.Rejected.class);
        assertThat(retry).isInstanceOf(Outcome.Rejected.class);
        assertThat(retry.replayed()).isTrue();
        assertThat(balance(a)).isEqualTo(55_000);
    }

    @Test
    void keyYangSamaMilikPenggunaLainTidakBertabrakan() {
        AppUser a = newUser("Pemilik Key A");
        AppUser b = newUser("Pemilik Key B");
        AppUser c = newUser("Penerima Key");
        fund(a, 10_000);
        fund(b, 10_000);

        var fromA = transfers.transfer(a.id(), "kunci-umum-12345", new TransferService.Command(c.email(), 1_000, ""));
        var fromB = transfers.transfer(b.id(), "kunci-umum-12345", new TransferService.Command(c.email(), 1_000, ""));

        assertThat(fromA.replayed()).isFalse();
        assertThat(fromB.replayed()).isFalse();
        assertThat(balance(c)).isEqualTo(2_000);
    }

    @Test
    void keyTidakValidDitolakSebelumApaPunDisimpan() {
        AppUser a = newUser("Key Pendek");
        AppUser b = newUser("Key Pendek B");
        assertThatThrownBy(() -> transfers.transfer(a.id(), "abc", new TransferService.Command(b.email(), 1_000, "")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo("invalid_idempotency_key"));
        assertThatThrownBy(() -> transfers.transfer(a.id(), "ada spasi di sini", new TransferService.Command(b.email(), 1_000, "")))
                .isInstanceOf(BusinessException.class);
        Long stored = jdbc.sql("SELECT count(*) FROM idempotency_keys WHERE user_id = :u").param("u", a.id()).query(Long.class).single();
        assertThat(stored).isZero();
    }
}
