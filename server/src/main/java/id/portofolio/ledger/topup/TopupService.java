package id.portofolio.ledger.topup;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.common.Rupiah;
import id.portofolio.ledger.config.AppProperties;
import id.portofolio.ledger.ledger.Account;
import id.portofolio.ledger.ledger.AccountRepository;
import id.portofolio.ledger.ledger.JournalDraft;
import id.portofolio.ledger.ledger.LedgerService;
import id.portofolio.ledger.ledger.Side;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

@Service
public class TopupService {

    private static final Logger log = LoggerFactory.getLogger(TopupService.class);

    private final TopupRepository topups;
    private final AccountRepository accounts;
    private final LedgerService ledger;
    private final GatewayClient gateway;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final AppProperties.Limits limits;

    public TopupService(
            TopupRepository topups,
            AccountRepository accounts,
            LedgerService ledger,
            GatewayClient gateway,
            TransactionTemplate tx,
            Clock clock,
            AppProperties props) {
        this.topups = topups;
        this.accounts = accounts;
        this.ledger = ledger;
        this.gateway = gateway;
        this.tx = tx;
        this.clock = clock;
        this.limits = props.limits();
    }

    public record Started(String orderId, String paymentUrl) {}

    /**
     * Membuat tagihan di gateway. Saldo belum berubah: uang baru masuk setelah gateway mengabarkan pembayaran lunas.
     * Sengaja tanpa transaksi database yang membungkus panggilan HTTP, supaya koneksi database tidak tertahan
     * selama menunggu gateway.
     */
    public Started start(long userId, long amount) {
        if (amount < limits.topupMin() || amount > limits.topupMax()) {
            throw new BusinessException(
                    "amount_out_of_range",
                    HttpStatus.BAD_REQUEST,
                    "Nominal top up harus antara " + Rupiah.format(limits.topupMin()) + " dan " + Rupiah.format(limits.topupMax()) + ".");
        }
        Account wallet = accounts.findWalletByUserId(userId)
                .orElseThrow(() -> new BusinessException("no_wallet", HttpStatus.UNPROCESSABLE_CONTENT, "Akun ini tidak punya dompet."));
        Instant now = clock.instant();
        long pending = topups.pendingSum(userId, now.minus(Duration.ofDays(1)));
        if (wallet.maxBalance() != null && wallet.balance() + pending + amount > wallet.maxBalance()) {
            throw new BusinessException(
                    "balance_limit_exceeded",
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "Saldo akan melebihi batas " + Rupiah.format(wallet.maxBalance())
                            + ". Top up maksimal " + Rupiah.format(Math.max(0, wallet.maxBalance() - wallet.balance() - pending)) + ".");
        }

        String orderId = "TOPUP-" + UUID.randomUUID();
        topups.insert(orderId, userId, amount, now);
        try {
            return new Started(orderId, gateway.createCharge(orderId, amount));
        } catch (RestClientException e) {
            log.warn("Gagal membuat tagihan {} di gateway", orderId, e);
            topups.markFailed(orderId);
            throw new BusinessException(
                    "gateway_unavailable", HttpStatus.BAD_GATEWAY, "Payment gateway sedang tidak bisa dihubungi. Coba lagi sebentar lagi.");
        }
    }

    public enum SettleResult {
        DIBUKUKAN,
        SUDAH_DIBUKUKAN,
        ORDER_TIDAK_DIKENAL,
        NOMINAL_BEDA
    }

    /**
     * Membukukan top-up yang sudah lunas di gateway. Aman dipanggil berkali-kali dan bersamaan dari jalur mana pun
     * (webhook, cek status, rekonsiliasi): baris top-up dikunci, dan jurnal punya external_ref unik.
     * Kalau dipanggil di dalam transaksi lain (rekonsiliasi), ikut transaksi itu.
     */
    public SettleResult settle(String orderId, long grossAmount, Instant settledAt, Topup.SettledVia via) {
        return tx.execute(status -> settleInTransaction(orderId, grossAmount, settledAt, via));
    }

    private SettleResult settleInTransaction(String orderId, long grossAmount, Instant settledAt, Topup.SettledVia via) {
        var found = topups.lock(orderId);
        if (found.isEmpty()) return SettleResult.ORDER_TIDAK_DIKENAL;
        Topup topup = found.get();
        if (topup.status() == Topup.Status.BERHASIL) return SettleResult.SUDAH_DIBUKUKAN;
        if (topup.amount() != grossAmount) {
            log.warn("Nominal {} beda: tagihan {}, gateway {}", orderId, topup.amount(), grossAmount);
            return SettleResult.NOMINAL_BEDA;
        }

        Account cash = accounts.getByCode(Account.GATEWAY_CASH);
        Account wallet = accounts.findWalletByUserId(topup.userId()).orElseThrow();
        UUID journalId = ledger.post(new JournalDraft(
                JournalDraft.Kind.TOPUP,
                "Top up lewat payment gateway",
                orderId,
                topup.userId(),
                settledAt,
                false,
                List.of(
                        new JournalDraft.Line(cash.id(), Side.D, grossAmount),
                        new JournalDraft.Line(wallet.id(), Side.K, grossAmount))));
        topups.markSettled(orderId, journalId, settledAt, via);
        return SettleResult.DIBUKUKAN;
    }

    public void markFailed(String orderId) {
        topups.markFailed(orderId);
    }

    /**
     * Menanyakan status langsung ke gateway. Dipakai saat pengguna menekan "Cek status",
     * untuk menutup celah kalau webhook tidak pernah sampai.
     */
    public Topup refresh(String orderId) {
        Topup topup = topups.find(orderId).orElseThrow();
        if (topup.status() != Topup.Status.MENUNGGU) return topup;
        try {
            gateway.status(orderId).ifPresent(status -> {
                switch (status.transactionStatus()) {
                    case "settlement" -> settle(orderId, status.amount(), status.settledAt(), Topup.SettledVia.CEK_STATUS);
                    case "cancel", "expire", "deny" -> markFailed(orderId);
                    default -> {}
                }
            });
        } catch (RestClientException e) {
            log.warn("Gagal cek status {} ke gateway", orderId, e);
            throw new BusinessException("gateway_unavailable", HttpStatus.BAD_GATEWAY, "Payment gateway sedang tidak bisa dihubungi.");
        }
        return topups.find(orderId).orElseThrow();
    }

    public List<Topup> recent(long userId, int limit) {
        return topups.recentForUser(userId, limit);
    }

    public Optional<Topup> find(String orderId) {
        return topups.find(orderId);
    }
}
