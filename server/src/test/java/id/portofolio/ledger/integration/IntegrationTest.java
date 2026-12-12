package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.TestcontainersConfiguration;
import id.portofolio.ledger.gateway.GatewaySimulator;
import id.portofolio.ledger.ledger.AccountRepository;
import id.portofolio.ledger.ledger.LedgerInvariants;
import id.portofolio.ledger.topup.Topup;
import id.portofolio.ledger.topup.TopupRepository;
import id.portofolio.ledger.topup.TopupService;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.User;
import id.portofolio.ledger.user.UserService;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Dasar test integrasi: aplikasi utuh dengan port acak dan Postgres sungguhan (Testcontainers).
 * Database tidak dibersihkan antar test, karena tabel jurnal memang tidak bisa dihapus.
 * Setiap test membuat pengguna sendiri dan memeriksa invarian buku besar di akhir.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.demo.enabled=false")
@Import(TestcontainersConfiguration.class)
abstract class IntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @LocalServerPort
    protected int port;

    @Autowired
    protected UserService users;

    @Autowired
    protected AccountRepository accounts;

    @Autowired
    protected TopupService topups;

    @Autowired
    protected TopupRepository topupRepository;

    @Autowired
    protected GatewaySimulator gateway;

    @Autowired
    protected LedgerInvariants invariants;

    @Autowired
    protected JdbcClient jdbc;

    @AfterEach
    void ledgerStillConsistent() {
        assertThat(invariants.violations()).as("invarian buku besar setelah test").isEmpty();
    }

    protected String baseUrl() {
        return "http://localhost:" + port;
    }

    protected AppUser newUser(String name) {
        String email = name.toLowerCase().replace(' ', '.') + "." + SEQ.incrementAndGet() + "." + System.nanoTime() + "@test.local";
        return users.register(name, email, "kata-sandi-panjang", User.Role.USER);
    }

    /** Mengisi saldo lewat jalur top-up sungguhan (tagihan di gateway + pembukuan), supaya invarian tetap terjaga. */
    protected void fund(AppUser user, long amount) {
        String orderId = "TOPUP-" + UUID.randomUUID();
        Instant now = Instant.now();
        topupRepository.insert(orderId, user.id(), amount, now);
        gateway.seedSettled(orderId, amount, now);
        assertThat(topups.settle(orderId, amount, now, Topup.SettledVia.WEBHOOK)).isEqualTo(TopupService.SettleResult.DIBUKUKAN);
    }

    protected long balance(AppUser user) {
        return accounts.findWalletByUserId(user.id()).orElseThrow().balance();
    }
}
