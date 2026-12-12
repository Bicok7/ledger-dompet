package id.portofolio.ledger.reconciliation;

import id.portofolio.ledger.config.ClockConfig;
import id.portofolio.ledger.ledger.LedgerInvariants;
import id.portofolio.ledger.topup.GatewayClient;
import id.portofolio.ledger.topup.Topup;
import id.portofolio.ledger.topup.TopupRepository;
import id.portofolio.ledger.topup.TopupService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private final GatewayClient gateway;
    private final TopupRepository topups;
    private final TopupService topupService;
    private final LedgerInvariants invariants;
    private final ReconciliationRepository runs;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ReconciliationService(
            GatewayClient gateway,
            TopupRepository topups,
            TopupService topupService,
            LedgerInvariants invariants,
            ReconciliationRepository runs,
            JdbcClient jdbc,
            TransactionTemplate tx,
            Clock clock) {
        this.gateway = gateway;
        this.topups = topups;
        this.topupService = topupService;
        this.invariants = invariants;
        this.runs = runs;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    public enum Trigger {
        JADWAL,
        MANUAL
    }

    /** Setiap pukul 00.30 WIB untuk tanggal kemarin, setelah semua pembayaran kemarin seharusnya sudah dilaporkan gateway. */
    @Scheduled(cron = "0 30 0 * * *", zone = "Asia/Jakarta")
    void scheduled() {
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        run(yesterday, Trigger.JADWAL).ifPresentOrElse(
                id -> log.info("Rekonsiliasi {} selesai, run #{}", yesterday, id),
                () -> log.info("Rekonsiliasi {} dilewati: sedang ada rekonsiliasi lain", yesterday));
    }

    /**
     * @return id run, atau kosong kalau rekonsiliasi lain sedang berjalan
     */
    public Optional<Long> run(LocalDate date, Trigger trigger) {
        Instant started = clock.instant();
        // Laporan gateway diambil sebelum transaksi dibuka, supaya koneksi database tidak tertahan menunggu HTTP.
        List<GatewayClient.Settlement> reported = gateway.settlements(date);

        return tx.execute(status -> {
            // Kunci advisory Postgres: rekonsiliasi terjadwal dan manual tidak boleh berjalan bersamaan.
            Boolean locked = jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtext('rekonsiliasi-harian'))").query(Boolean.class).single();
            if (!locked) return Optional.<Long>empty();

            Instant from = date.atStartOfDay(ClockConfig.ZONE).toInstant();
            Instant to = date.plusDays(1).atStartOfDay(ClockConfig.ZONE).toInstant();
            List<Topup> booked = topups.settledBetween(from, to);

            var result = Reconciler.compare(
                    reported.stream().map(s -> new Reconciler.Record(s.orderId(), s.amount())).toList(),
                    booked.stream().map(t -> new Reconciler.Record(t.orderId(), t.amount())).toList());

            int autoFixed = 0;
            List<ReconciliationRepository.Item> items = new ArrayList<>();
            for (var d : result.differences()) {
                boolean fixed = false;
                if (d.kind() == Reconciler.Kind.TIDAK_ADA_DI_BUKU) {
                    var settlement = reported.stream().filter(s -> s.orderId().equals(d.orderId())).findFirst().orElseThrow();
                    var outcome = topupService.settle(d.orderId(), settlement.amount(), settlement.settledAt(), Topup.SettledVia.REKONSILIASI);
                    fixed = outcome == TopupService.SettleResult.DIBUKUKAN;
                }
                if (fixed) autoFixed++;
                items.add(new ReconciliationRepository.Item(d.orderId(), d.kind(), d.gatewayAmount(), d.ledgerAmount(), fixed));
            }

            List<String> problems = invariants.violations();
            long runId = runs.insert(new ReconciliationRepository.NewRun(
                    date,
                    Timestamp.from(started),
                    Timestamp.from(clock.instant()),
                    trigger,
                    result.matched(),
                    autoFixed,
                    items.size() - autoFixed,
                    problems.isEmpty(),
                    String.join("\n", problems)));
            runs.insertItems(runId, items);
            if (!problems.isEmpty()) log.error("Invarian buku besar dilanggar: {}", problems);
            return Optional.of(runId);
        });
    }
}
