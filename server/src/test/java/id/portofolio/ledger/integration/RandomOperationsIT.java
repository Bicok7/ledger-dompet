package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.transfer.TransferService;
import id.portofolio.ledger.user.AppUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Ratusan operasi acak (top-up dan transfer, sebagian pasti ditolak) dari banyak thread sekaligus.
 * Yang diperiksa bukan hasil tiap operasi, tapi bahwa uang tidak tercipta atau hilang:
 * total saldo para pengguna harus sama dengan total top-up mereka.
 */
class RandomOperationsIT extends IntegrationTest {

    @Autowired
    TransferService transfers;

    @Test
    void uangTidakTerciptaAtauHilang() throws Exception {
        List<AppUser> people = new ArrayList<>();
        for (int i = 0; i < 6; i++) people.add(newUser("Acak " + i));
        AtomicLong toppedUp = new AtomicLong();
        long seed = 20261130L;

        List<Future<?>> futures = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int t = 0; t < 8; t++) {
                Random random = new Random(seed + t);
                futures.add(pool.submit(() -> {
                    for (int op = 0; op < 60; op++) {
                        AppUser from = people.get(random.nextInt(people.size()));
                        if (random.nextInt(4) == 0) {
                            long amount = 10_000L * (1 + random.nextInt(20));
                            fund(from, amount);
                            toppedUp.addAndGet(amount);
                        } else {
                            AppUser to = people.get(random.nextInt(people.size()));
                            long amount = 1_000L * (1 + random.nextInt(150));
                            // Termasuk transfer ke diri sendiri dan saldo kurang: harus ditolak tanpa efek samping.
                            transfers.transfer(from.id(), UUID.randomUUID().toString(), new TransferService.Command(to.email(), amount, ""));
                        }
                    }
                    return null;
                }));
            }
        }
        for (var f : futures) f.get();

        long total = people.stream().mapToLong(this::balance).sum();
        assertThat(total).isEqualTo(toppedUp.get());
        assertThat(people).allSatisfy(p -> assertThat(balance(p)).isNotNegative());
    }
}
