package id.portofolio.ledger.api;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.ledger.Account;
import id.portofolio.ledger.ledger.AccountRepository;
import id.portofolio.ledger.ledger.LedgerInvariants;
import id.portofolio.ledger.reconciliation.ReconciliationRepository;
import id.portofolio.ledger.reconciliation.ReconciliationService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

/** Untuk tim keuangan. Akses dibatasi ke peran ADMIN di SecurityConfig. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminApiController {

    private final AccountRepository accounts;
    private final LedgerInvariants invariants;
    private final ReconciliationService reconciliation;
    private final ReconciliationRepository runs;
    private final JdbcClient jdbc;
    private final Clock clock;

    public AdminApiController(
            AccountRepository accounts,
            LedgerInvariants invariants,
            ReconciliationService reconciliation,
            ReconciliationRepository runs,
            JdbcClient jdbc,
            Clock clock) {
        this.accounts = accounts;
        this.invariants = invariants;
        this.reconciliation = reconciliation;
        this.runs = runs;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record AccountView(String code, String name, String type, long balance, Long maxBalance) {
        static AccountView of(Account a) {
            return new AccountView(a.code(), a.name(), a.type() == Account.Type.ASET ? "asset" : "liability", a.balance(), a.maxBalance());
        }
    }

    /** @param violations kosong berarti semua pemeriksaan invarian lolos */
    public record Ledger(LedgerInvariants.Totals totals, List<String> violations, List<AccountView> accounts) {}

    @GetMapping("/ledger")
    public Ledger ledger() {
        return new Ledger(invariants.totals(), invariants.violations(), accounts.findAll().stream().map(AccountView::of).toList());
    }

    public record Runs(LocalDate today, List<ReconciliationRepository.Run> runs) {}

    @GetMapping("/reconciliations")
    public Runs runs() {
        return new Runs(LocalDate.now(clock), runs.recent(30));
    }

    public record RunBody(String date) {}

    public record RunStarted(long id) {}

    @PostMapping("/reconciliations")
    public ResponseEntity<RunStarted> run(@RequestBody RunBody body) {
        LocalDate date;
        try {
            date = LocalDate.parse(body.date() == null ? "" : body.date());
        } catch (DateTimeParseException e) {
            throw new ApiErrors.InvalidInput(Map.of("date", "Pilih tanggal yang valid."));
        }
        if (date.isAfter(LocalDate.now(clock))) {
            throw new ApiErrors.InvalidInput(Map.of("date", "Tanggal tidak boleh di masa depan."));
        }
        try {
            long id = reconciliation.run(date, ReconciliationService.Trigger.MANUAL)
                    .orElseThrow(() -> new BusinessException(
                            "reconciliation_running", HttpStatus.CONFLICT, "Rekonsiliasi lain sedang berjalan. Coba lagi sebentar lagi."));
            return ResponseEntity.status(HttpStatus.CREATED).body(new RunStarted(id));
        } catch (RestClientException e) {
            throw new BusinessException(
                    "gateway_unavailable", HttpStatus.BAD_GATEWAY, "Laporan dari payment gateway tidak bisa diambil. Coba lagi nanti.");
        }
    }

    public record RunDetail(ReconciliationRepository.Run run, List<ReconciliationRepository.Item> items) {}

    @GetMapping("/reconciliations/{id}")
    public RunDetail run(@PathVariable long id) {
        var run = runs.find(id)
                .orElseThrow(() -> new BusinessException("reconciliation_not_found", HttpStatus.NOT_FOUND, "Rekonsiliasi tidak ditemukan."));
        return new RunDetail(run, runs.items(id));
    }

    public record WebhookEvent(long id, Instant receivedAt, String orderId, boolean signatureValid, String outcome) {}

    @GetMapping("/webhooks")
    public List<WebhookEvent> webhooks() {
        return jdbc.sql("SELECT * FROM webhook_events ORDER BY id DESC LIMIT 50")
                .query((rs, i) -> new WebhookEvent(
                        rs.getLong("id"),
                        rs.getTimestamp("received_at").toInstant(),
                        rs.getString("order_id"),
                        rs.getBoolean("signature_valid"),
                        rs.getString("outcome")))
                .list();
    }
}
