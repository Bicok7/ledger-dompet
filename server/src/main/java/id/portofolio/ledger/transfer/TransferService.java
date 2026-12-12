package id.portofolio.ledger.transfer;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.common.Hashing;
import id.portofolio.ledger.common.Rupiah;
import id.portofolio.ledger.config.AppProperties;
import id.portofolio.ledger.ledger.Account;
import id.portofolio.ledger.ledger.AccountRepository;
import id.portofolio.ledger.ledger.JournalDraft;
import id.portofolio.ledger.ledger.LedgerService;
import id.portofolio.ledger.ledger.Side;
import id.portofolio.ledger.user.User;
import id.portofolio.ledger.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class TransferService {

    /** Huruf, angka, dan tanda baca umum. Cukup untuk UUID maupun key buatan klien. */
    private static final Pattern KEY = Pattern.compile("^[\\x21-\\x7E]{8,255}$");
    private static final int NOTE_MAX = 100;

    private final UserRepository users;
    private final AccountRepository accounts;
    private final LedgerService ledger;
    private final IdempotencyStore idempotency;
    private final JsonMapper json;
    private final Clock clock;
    private final AppProperties.Limits limits;

    public TransferService(
            UserRepository users,
            AccountRepository accounts,
            LedgerService ledger,
            IdempotencyStore idempotency,
            JsonMapper json,
            Clock clock,
            AppProperties props) {
        this.users = users;
        this.accounts = accounts;
        this.ledger = ledger;
        this.idempotency = idempotency;
        this.json = json;
        this.clock = clock;
        this.limits = props.limits();
    }

    public record Command(String recipientEmail, long amount, String note) {

        public Command {
            recipientEmail = recipientEmail == null ? "" : recipientEmail.strip();
            note = note == null ? "" : note.strip();
        }

        /** Sidik isi permintaan. Email tidak peka huruf besar-kecil, sama seperti saat mencari penerima. */
        String hash() {
            return Hashing.sha256Hex(recipientEmail.toLowerCase() + "\n" + amount + "\n" + note);
        }
    }

    public record Receipt(
            UUID id, String recipientName, String recipientEmail, long amount, String note, Instant occurredAt, long balanceAfter) {}

    public record Rejection(String code, String message, int status) {}

    public sealed interface Outcome {
        boolean replayed();

        record Done(Receipt receipt, boolean replayed) implements Outcome {}

        record Rejected(Rejection rejection, boolean replayed) implements Outcome {}
    }

    /**
     * Memindahkan saldo dari pengirim ke penerima.
     *
     * <p>Kesalahan format (nominal di luar batas, key tidak valid) dilempar langsung dan tidak disimpan.
     * Penolakan bisnis (saldo kurang, penerima tidak ada) disimpan bersama key-nya, supaya permintaan ulang
     * dengan key yang sama selalu mendapat jawaban yang sama, walau saldo sudah diisi di antaranya.
     */
    @Transactional
    public Outcome transfer(long senderId, String idempotencyKey, Command command) {
        validate(idempotencyKey, command);
        String hash = command.hash();

        var claim = idempotency.claim(senderId, idempotencyKey, hash);
        if (claim instanceof IdempotencyStore.Claim.Existing existing) {
            if (!existing.requestHash().equals(hash)) {
                throw new BusinessException(
                        "idempotency_key_reused",
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "Idempotency key ini sudah dipakai untuk transfer dengan isi berbeda.");
            }
            return existing.status() == 201
                    ? new Outcome.Done(json.readValue(existing.body(), Receipt.class), true)
                    : new Outcome.Rejected(json.readValue(existing.body(), Rejection.class), true);
        }

        try {
            Receipt receipt = execute(senderId, command);
            idempotency.complete(senderId, idempotencyKey, 201, json.writeValueAsString(receipt), receipt.id());
            return new Outcome.Done(receipt, false);
        } catch (BusinessException e) {
            var rejection = new Rejection(e.code(), e.getMessage(), e.status().value());
            idempotency.complete(senderId, idempotencyKey, rejection.status(), json.writeValueAsString(rejection), null);
            return new Outcome.Rejected(rejection, false);
        }
    }

    /** Dipakai halaman konfirmasi: memeriksa penerima tanpa memindahkan uang. */
    @Transactional(readOnly = true)
    public User previewRecipient(long senderId, String recipientEmail) {
        User recipient = users.findByEmail(recipientEmail)
                .filter(u -> u.role() == User.Role.USER)
                .orElseThrow(() -> new BusinessException(
                        "recipient_not_found", HttpStatus.UNPROCESSABLE_CONTENT, "Tidak ada pengguna dengan email itu."));
        if (recipient.id() == senderId) {
            throw new BusinessException("self_transfer", HttpStatus.UNPROCESSABLE_CONTENT, "Tidak bisa transfer ke dompet sendiri.");
        }
        return recipient;
    }

    private Receipt execute(long senderId, Command command) {
        User recipient = previewRecipient(senderId, command.recipientEmail());
        Account from = accounts.findWalletByUserId(senderId).orElseThrow(() -> new BusinessException(
                "no_wallet", HttpStatus.UNPROCESSABLE_CONTENT, "Akun ini tidak punya dompet."));
        Account to = accounts.findWalletByUserId(recipient.id()).orElseThrow();
        String note = command.note().strip();
        Instant now = clock.instant();

        // Dompet adalah akun kewajiban: debit mengurangi saldo pengirim, kredit menambah saldo penerima.
        UUID journalId = ledger.post(new JournalDraft(
                JournalDraft.Kind.TRANSFER,
                note.isEmpty() ? "Transfer" : note,
                null,
                senderId,
                now,
                true,
                List.of(
                        new JournalDraft.Line(from.id(), Side.D, command.amount()),
                        new JournalDraft.Line(to.id(), Side.K, command.amount()))));
        long balanceAfter = accounts.findWalletByUserId(senderId).orElseThrow().balance();
        return new Receipt(journalId, recipient.name(), recipient.email(), command.amount(), note, now, balanceAfter);
    }

    private void validate(String key, Command command) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new BusinessException(
                    "invalid_idempotency_key", HttpStatus.BAD_REQUEST, "Idempotency key wajib diisi, 8 sampai 255 karakter tanpa spasi.");
        }
        if (command.recipientEmail().isEmpty()) {
            throw new BusinessException("recipient_required", HttpStatus.BAD_REQUEST, "Isi email penerima.");
        }
        if (command.amount() < limits.transferMin() || command.amount() > limits.transferMax()) {
            throw new BusinessException(
                    "amount_out_of_range",
                    HttpStatus.BAD_REQUEST,
                    "Nominal transfer harus antara " + Rupiah.format(limits.transferMin()) + " dan " + Rupiah.format(limits.transferMax()) + ".");
        }
        if (command.note().length() > NOTE_MAX) {
            throw new BusinessException("note_too_long", HttpStatus.BAD_REQUEST, "Catatan maksimal " + NOTE_MAX + " karakter.");
        }
    }

    @Scheduled(cron = "0 15 * * * *", zone = "Asia/Jakarta")
    void purgeOldKeys() {
        idempotency.deleteOlderThan(clock.instant(), Duration.ofHours(24));
    }
}
