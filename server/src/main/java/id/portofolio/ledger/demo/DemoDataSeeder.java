package id.portofolio.ledger.demo;

import id.portofolio.ledger.config.ClockConfig;
import id.portofolio.ledger.gateway.GatewaySimulator;
import id.portofolio.ledger.ledger.AccountRepository;
import id.portofolio.ledger.ledger.JournalDraft;
import id.portofolio.ledger.ledger.LedgerService;
import id.portofolio.ledger.ledger.Side;
import id.portofolio.ledger.reconciliation.ReconciliationService;
import id.portofolio.ledger.topup.Topup;
import id.portofolio.ledger.topup.TopupRepository;
import id.portofolio.ledger.topup.TopupService;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.User;
import id.portofolio.ledger.user.UserRepository;
import id.portofolio.ledger.user.UserService;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Mengisi akun demo dengan riwayat tiga minggu terakhir, sekali saja saat pertama kali aplikasi jalan.
 * Semua saldo dibuat lewat jalur yang sama dengan pengguna sungguhan (top-up dan transfer berjurnal),
 * jadi data demo juga lolos pemeriksaan invarian buku besar.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final DemoAccounts demo;
    private final UserRepository userRepository;
    private final UserService users;
    private final AccountRepository accounts;
    private final LedgerService ledger;
    private final TopupRepository topupRepository;
    private final TopupService topups;
    private final GatewaySimulator gateway;
    private final ReconciliationService reconciliation;
    private final TransactionTemplate tx;
    private final Clock clock;

    public DemoDataSeeder(
            DemoAccounts demo,
            UserRepository userRepository,
            UserService users,
            AccountRepository accounts,
            LedgerService ledger,
            TopupRepository topupRepository,
            TopupService topups,
            GatewaySimulator gateway,
            ReconciliationService reconciliation,
            TransactionTemplate tx,
            Clock clock) {
        this.demo = demo;
        this.userRepository = userRepository;
        this.users = users;
        this.accounts = accounts;
        this.ledger = ledger;
        this.topupRepository = topupRepository;
        this.topups = topups;
        this.gateway = gateway;
        this.reconciliation = reconciliation;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!demo.enabled() || userRepository.findByEmail(DemoAccounts.USER_EMAIL).isPresent()) return;

        AppUser rina = users.register("Rina Wulandari", DemoAccounts.USER_EMAIL, randomPassword(), User.Role.USER);
        AppUser budi = users.register("Budi Santoso", "budi@demo.test", randomPassword(), User.Role.USER);
        AppUser sari = users.register("Sari Lestari", "sari@demo.test", randomPassword(), User.Role.USER);
        users.register("Admin Keuangan", DemoAccounts.ADMIN_EMAIL, randomPassword(), User.Role.ADMIN);

        topup(rina, 1_000_000, at(20, 9, 12));
        topup(budi, 750_000, at(18, 13, 40));
        topup(sari, 500_000, at(18, 19, 5));
        transfer(rina, budi, 150_000, "Patungan kado ulang tahun", at(17, 12, 10));
        transfer(sari, rina, 85_000, "Bayar makan siang", at(12, 13, 22));
        transfer(rina, sari, 250_000, "Sewa tenda camping", at(9, 20, 15));
        topup(rina, 300_000, at(6, 8, 30));
        transfer(budi, rina, 40_000, "Ongkos parkir", at(4, 18, 2));
        transfer(rina, budi, 60_000, "Kopi", at(2, 10, 45));

        // Kemarin malam: pembayaran lunas di gateway, tapi webhook-nya tidak pernah sampai.
        // Rekonsiliasi untuk tanggal kemarin akan menemukannya dan membukukannya.
        Instant lost = at(1, 21, 30);
        String lostOrder = "TOPUP-" + UUID.randomUUID();
        topupRepository.insert(lostOrder, rina.id(), 200_000, lost.minusSeconds(60));
        gateway.seedSettled(lostOrder, 200_000, lost);

        // Riwayat rekonsiliasi untuk hari-hari yang ada top up-nya. Tanggal kemarin sengaja dibiarkan,
        // supaya di halaman admin rekonsiliasinya bisa dijalankan dan selisihnya terlihat.
        LocalDate today = LocalDate.now(clock);
        for (int daysAgo : new int[] {20, 18, 6}) {
            reconciliation.run(today.minusDays(daysAgo), ReconciliationService.Trigger.JADWAL);
        }
        log.info("Akun demo dibuat: {} dan {}", DemoAccounts.USER_EMAIL, DemoAccounts.ADMIN_EMAIL);
    }

    private void topup(AppUser user, long amount, Instant settledAt) {
        String orderId = "TOPUP-" + UUID.randomUUID();
        topupRepository.insert(orderId, user.id(), amount, settledAt.minusSeconds(60));
        gateway.seedSettled(orderId, amount, settledAt);
        topups.settle(orderId, amount, settledAt, Topup.SettledVia.WEBHOOK);
    }

    private void transfer(AppUser from, AppUser to, long amount, String note, Instant at) {
        tx.executeWithoutResult(status -> ledger.post(new JournalDraft(
                JournalDraft.Kind.TRANSFER,
                note,
                null,
                from.id(),
                at,
                true,
                List.of(
                        new JournalDraft.Line(accounts.findWalletByUserId(from.id()).orElseThrow().id(), Side.D, amount),
                        new JournalDraft.Line(accounts.findWalletByUserId(to.id()).orElseThrow().id(), Side.K, amount)))));
    }

    private Instant at(int daysAgo, int hour, int minute) {
        return LocalDate.now(clock).minusDays(daysAgo).atTime(LocalTime.of(hour, minute)).atZone(ClockConfig.ZONE).toInstant();
    }

    /** Akun demo dimasuki lewat tombol, bukan kata sandi. Kata sandinya acak dan tidak disimpan di mana pun. */
    private static String randomPassword() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
