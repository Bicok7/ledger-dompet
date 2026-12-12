package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.transfer.TransferService;
import id.portofolio.ledger.transfer.TransferService.Outcome;
import id.portofolio.ledger.user.AppUser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TransferConcurrencyIT extends IntegrationTest {

    @Autowired
    TransferService transfers;

    private Outcome send(AppUser from, AppUser to, long amount) {
        return transfers.transfer(from.id(), UUID.randomUUID().toString(), new TransferService.Command(to.email(), amount, ""));
    }

    /** Menjalankan semua tugas serentak: semua thread menunggu di gerbang yang sama, lalu dilepas bersamaan. */
    private static <T> List<T> concurrently(int threads, List<Callable<T>> tasks) throws Exception {
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    return task.call();
                }));
            }
            gate.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) results.add(f.get());
            return results;
        }
    }

    @Test
    void duaTransferBersamaanYangMelebihiSaldoHanyaSatuYangBerhasil() throws Exception {
        AppUser rina = newUser("Rina Dua");
        AppUser budi = newUser("Budi Dua");
        AppUser sari = newUser("Sari Dua");
        fund(rina, 100_000);

        var results = concurrently(2, List.of(() -> send(rina, budi, 70_000), () -> send(rina, sari, 70_000)));

        assertThat(results).filteredOn(r -> r instanceof Outcome.Done).hasSize(1);
        assertThat(results).filteredOn(r -> r instanceof Outcome.Rejected rej && rej.rejection().code().equals("insufficient_balance")).hasSize(1);
        assertThat(balance(rina)).isEqualTo(30_000);
        assertThat(balance(budi) + balance(sari)).isEqualTo(70_000);
    }

    @Test
    void limaPuluhTransferBersamaanDariSatuDompet() throws Exception {
        AppUser sender = newUser("Pengirim Banyak");
        AppUser receiver = newUser("Penerima Banyak");
        fund(sender, 1_000_000);

        List<Callable<Outcome>> tasks = new ArrayList<>();
        for (int i = 0; i < 50; i++) tasks.add(() -> send(sender, receiver, 30_000));
        var results = concurrently(16, tasks);

        // 1.000.000 / 30.000 = 33 transfer muat, sisa 10.000.
        assertThat(results).filteredOn(r -> r instanceof Outcome.Done).hasSize(33);
        assertThat(results).filteredOn(r -> r instanceof Outcome.Rejected).hasSize(17);
        assertThat(balance(sender)).isEqualTo(10_000);
        assertThat(balance(receiver)).isEqualTo(990_000);
    }

    @Test
    void transferBolakBalikBersamaanTidakDeadlock() throws Exception {
        AppUser a = newUser("Arah A");
        AppUser b = newUser("Arah B");
        fund(a, 500_000);
        fund(b, 500_000);

        List<Callable<Outcome>> tasks = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            tasks.add(() -> send(a, b, 1_000));
            tasks.add(() -> send(b, a, 1_000));
        }
        // Tanpa urutan kunci yang konsisten, sebagian transfer ini akan gagal karena deadlock yang dideteksi Postgres.
        var results = concurrently(16, tasks);

        assertThat(results).allMatch(r -> r instanceof Outcome.Done);
        assertThat(balance(a)).isEqualTo(500_000);
        assertThat(balance(b)).isEqualTo(500_000);
    }

    @Test
    void transferKeDiriSendiriDanPenerimaTakDikenalDitolak() {
        AppUser a = newUser("Diri Sendiri");
        fund(a, 10_000);

        var self = transfers.transfer(a.id(), UUID.randomUUID().toString(), new TransferService.Command(a.email(), 1_000, ""));
        var unknown = transfers.transfer(a.id(), UUID.randomUUID().toString(), new TransferService.Command("tidak.ada@test.local", 1_000, ""));

        assertThat(self).isInstanceOfSatisfying(Outcome.Rejected.class, r -> assertThat(r.rejection().code()).isEqualTo("self_transfer"));
        assertThat(unknown).isInstanceOfSatisfying(Outcome.Rejected.class, r -> assertThat(r.rejection().code()).isEqualTo("recipient_not_found"));
        assertThat(balance(a)).isEqualTo(10_000);
    }

    @Test
    void transferYangMembuatSaldoPenerimaMelebihiBatasDitolak() {
        AppUser kaya = newUser("Hampir Penuh");
        AppUser pengirim = newUser("Pengirim Batas");
        fund(kaya, 19_990_000);
        fund(pengirim, 20_000);

        var result = send(pengirim, kaya, 20_000);

        assertThat(result).isInstanceOfSatisfying(Outcome.Rejected.class, r -> assertThat(r.rejection().code()).isEqualTo("balance_limit_exceeded"));
        assertThat(balance(kaya)).isEqualTo(19_990_000);
        assertThat(send(pengirim, kaya, 10_000)).isInstanceOf(Outcome.Done.class);
        assertThat(balance(kaya)).isEqualTo(20_000_000);
    }
}
