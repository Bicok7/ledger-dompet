package id.portofolio.ledger.api;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.ledger.Account;
import id.portofolio.ledger.ledger.AccountRepository;
import id.portofolio.ledger.ledger.Side;
import id.portofolio.ledger.ledger.StatementRepository;
import id.portofolio.ledger.topup.Topup;
import id.portofolio.ledger.topup.TopupService;
import id.portofolio.ledger.transfer.TransferService;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.User;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Saldo, riwayat, dan transfer. Dipakai aplikasi desktop maupun skrip dengan token pribadi. Nominal dalam rupiah utuh. */
@RestController
@RequestMapping("/api/v1")
public class WalletApiController {

    private static final int PAGE_MAX = 100;

    private final AccountRepository accounts;
    private final StatementRepository statements;
    private final TransferService transfers;
    private final TopupService topups;
    private final Clock clock;

    public WalletApiController(
            AccountRepository accounts,
            StatementRepository statements,
            TransferService transfers,
            TopupService topups,
            Clock clock) {
        this.accounts = accounts;
        this.statements = statements;
        this.transfers = transfers;
        this.topups = topups;
        this.clock = clock;
    }

    public record Balance(long balance, String currency) {}

    @GetMapping("/balance")
    public Balance balance(@AuthenticationPrincipal AppUser user) {
        return new Balance(wallet(user).balance(), "IDR");
    }

    public record Transaction(UUID id, String type, String description, String counterparty, long amount, long balanceAfter, Instant occurredAt) {
        static Transaction of(StatementRepository.Line l) {
            return new Transaction(
                    l.journalId(), l.kind().name().toLowerCase(), l.description(), l.counterparty(), l.amount(), l.balanceAfter(), l.occurredAt());
        }
    }

    public record Month(long incoming, long outgoing, int count) {}

    public record Summary(long balance, Long maxBalance, Month thisMonth, List<Transaction> recent, List<TopupApiController.TopupView> pendingTopups) {}

    /** Semua yang dibutuhkan layar beranda dalam satu panggilan. */
    @GetMapping("/summary")
    public Summary summary(@AuthenticationPrincipal AppUser user) {
        Account wallet = wallet(user);
        Instant monthStart = LocalDate.now(clock).withDayOfMonth(1).atStartOfDay(clock.getZone()).toInstant();
        var month = statements.summarySince(wallet.id(), monthStart);
        var recent = statements.history(wallet.id(), StatementRepository.Direction.SEMUA, null, 6).stream()
                .map(Transaction::of)
                .toList();
        var pending = topups.recent(user.id(), 10).stream()
                .filter(t -> t.status() == Topup.Status.MENUNGGU)
                .map(TopupApiController.TopupView::of)
                .toList();
        return new Summary(
                wallet.balance(), wallet.maxBalance(), new Month(month.incoming(), month.outgoing(), month.count()), recent, pending);
    }

    public record TransactionPage(List<Transaction> data, Long nextCursor) {}

    /** Paginasi pakai cursor: kirim {@code next_cursor} sebagai {@code before} untuk halaman berikutnya. */
    @GetMapping("/transactions")
    public TransactionPage transactions(
            @AuthenticationPrincipal AppUser user,
            @RequestParam(required = false) Long before,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "all") String direction) {
        var dir = switch (direction) {
            case "in" -> StatementRepository.Direction.MASUK;
            case "out" -> StatementRepository.Direction.KELUAR;
            case "all" -> StatementRepository.Direction.SEMUA;
            default -> throw new BusinessException("invalid_direction", HttpStatus.BAD_REQUEST, "direction harus all, in, atau out.");
        };
        int size = Math.clamp(limit, 1, PAGE_MAX);
        // Ambil satu lebih banyak untuk tahu apakah masih ada halaman berikutnya.
        var lines = statements.history(wallet(user).id(), dir, before, size + 1);
        boolean more = lines.size() > size;
        var page = lines.subList(0, Math.min(size, lines.size()));
        return new TransactionPage(page.stream().map(Transaction::of).toList(), more ? page.getLast().entryId() : null);
    }

    public record EntryView(String accountCode, String accountName, String side, long amount) {}

    /**
     * @param amount       dari sudut pandang pengguna: positif kalau uang masuk ke dompetnya, negatif kalau keluar
     * @param counterparty akun lawan transaksi
     */
    public record TransactionDetail(
            UUID id,
            String type,
            String description,
            String externalRef,
            Instant occurredAt,
            long amount,
            String counterparty,
            List<EntryView> entries,
            long totalDebit,
            long totalCredit) {}

    /** Detail transaksi beserta baris jurnal double-entry-nya. Hanya pihak yang terlibat (atau admin) yang boleh melihat. */
    @GetMapping("/transactions/{id}")
    public TransactionDetail transaction(@AuthenticationPrincipal AppUser user, @PathVariable UUID id) {
        // 404, bukan 403: orang lain tidak perlu tahu bahwa transaksi dengan id itu ada.
        var notFound = new BusinessException("transaction_not_found", HttpStatus.NOT_FOUND, "Transaksi tidak ditemukan.");
        var journal = statements.findJournal(id).orElseThrow(() -> notFound);
        var entries = statements.entries(id);
        var mine = entries.stream().filter(e -> e.ownerUserId() != null && e.ownerUserId() == user.id()).findFirst();
        if (mine.isEmpty() && !user.isAdmin()) throw notFound;

        long amount = mine.map(e -> e.side() == Side.K ? e.amount() : -e.amount()).orElse(entries.getFirst().amount());
        var counterparty = entries.stream()
                .filter(e -> mine.isEmpty() || e.accountId() != mine.get().accountId())
                .findFirst()
                .orElseThrow();
        long debit = entries.stream().filter(e -> e.side() == Side.D).mapToLong(StatementRepository.Entry::amount).sum();
        long credit = entries.stream().filter(e -> e.side() == Side.K).mapToLong(StatementRepository.Entry::amount).sum();
        return new TransactionDetail(
                journal.id(),
                journal.kind().name().toLowerCase(),
                journal.description(),
                journal.externalRef(),
                journal.occurredAt(),
                amount,
                counterparty.accountName(),
                entries.stream().map(e -> new EntryView(e.accountCode(), e.accountName(), e.side().name(), e.amount())).toList(),
                debit,
                credit);
    }

    public record Recipient(String name, String email) {}

    /** Memeriksa penerima sebelum transfer, supaya pengguna bisa memastikan namanya benar. Tidak memindahkan uang. */
    @GetMapping("/recipients")
    public Recipient recipient(@AuthenticationPrincipal AppUser user, @RequestParam String email) {
        User found = transfers.previewRecipient(user.id(), email);
        return new Recipient(found.name(), found.email());
    }

    public record TransferBody(String recipientEmail, Long amount, String note) {}

    /**
     * Header {@code Idempotency-Key} wajib. Mengirim ulang permintaan yang sama dengan key yang sama
     * mengembalikan respons pertama, dengan header {@code Idempotent-Replayed: true}.
     */
    @PostMapping("/transfers")
    public ResponseEntity<?> transfer(
            @AuthenticationPrincipal AppUser user,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody TransferBody body) {
        if (body.amount() == null) {
            throw new BusinessException("amount_required", HttpStatus.BAD_REQUEST, "amount wajib diisi.");
        }
        var outcome = transfers.transfer(user.id(), key, new TransferService.Command(body.recipientEmail(), body.amount(), body.note()));
        var response = switch (outcome) {
            case TransferService.Outcome.Done done -> ResponseEntity.status(HttpStatus.CREATED).<Object>body(done.receipt());
            case TransferService.Outcome.Rejected rejected -> {
                var r = rejected.rejection();
                HttpStatus status = HttpStatus.valueOf(r.status());
                yield ResponseEntity.status(status).<Object>body(ApiErrors.problem(status, r.code(), r.message()));
            }
        };
        return outcome.replayed()
                ? ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders()).header("Idempotent-Replayed", "true").body(response.getBody())
                : response;
    }

    private Account wallet(AppUser user) {
        return accounts.findWalletByUserId(user.id())
                .orElseThrow(() -> new BusinessException("no_wallet", HttpStatus.UNPROCESSABLE_CONTENT, "Akun ini tidak punya dompet."));
    }
}
