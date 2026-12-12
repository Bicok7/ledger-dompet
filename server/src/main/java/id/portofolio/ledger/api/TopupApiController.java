package id.portofolio.ledger.api;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.topup.Topup;
import id.portofolio.ledger.topup.TopupService;
import id.portofolio.ledger.user.AppUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Top up: membuat tagihan di gateway, lalu menunggu kabar lunas. Saldo bertambah lewat webhook,
 * lewat "cek status" yang diminta pengguna, atau lewat rekonsiliasi harian, mana yang lebih dulu.
 */
@RestController
@RequestMapping("/api/v1/topups")
public class TopupApiController {

    private final TopupService topups;

    public TopupApiController(TopupService topups) {
        this.topups = topups;
    }

    /**
     * @param status     {@code pending}, {@code paid}, atau {@code failed}
     * @param settledVia jalur yang membukukan: {@code webhook}, {@code status_check}, atau {@code reconciliation}
     */
    public record TopupView(String orderId, long amount, String status, Instant createdAt, Instant settledAt, String settledVia, UUID transactionId) {
        static TopupView of(Topup t) {
            String status = switch (t.status()) {
                case MENUNGGU -> "pending";
                case BERHASIL -> "paid";
                case GAGAL -> "failed";
            };
            String via = t.settledVia() == null ? null : switch (t.settledVia()) {
                case WEBHOOK -> "webhook";
                case CEK_STATUS -> "status_check";
                case REKONSILIASI -> "reconciliation";
            };
            return new TopupView(t.orderId(), t.amount(), status, t.createdAt(), t.settledAt(), via, t.journalId());
        }
    }

    public record TopupBody(Long amount) {}

    public record TopupStarted(String orderId, String paymentUrl) {}

    @PostMapping
    public ResponseEntity<TopupStarted> start(@AuthenticationPrincipal AppUser user, @RequestBody TopupBody body) {
        if (body.amount() == null) {
            throw new BusinessException("amount_required", HttpStatus.BAD_REQUEST, "amount wajib diisi.");
        }
        var started = topups.start(user.id(), body.amount());
        return ResponseEntity.status(HttpStatus.CREATED).body(new TopupStarted(started.orderId(), started.paymentUrl()));
    }

    @GetMapping
    public List<TopupView> recent(@AuthenticationPrincipal AppUser user) {
        return topups.recent(user.id(), 10).stream().map(TopupView::of).toList();
    }

    @GetMapping("/{orderId}")
    public TopupView find(@AuthenticationPrincipal AppUser user, @PathVariable String orderId) {
        return TopupView.of(owned(user, orderId));
    }

    /** Menanyakan status langsung ke gateway. Berguna kalau webhook terlambat atau tidak pernah datang. */
    @PostMapping("/{orderId}/check")
    public TopupView check(@AuthenticationPrincipal AppUser user, @PathVariable String orderId) {
        owned(user, orderId);
        return TopupView.of(topups.refresh(orderId));
    }

    private Topup owned(AppUser user, String orderId) {
        return topups.find(orderId)
                .filter(t -> t.userId() == user.id())
                .orElseThrow(() -> new BusinessException("topup_not_found", HttpStatus.NOT_FOUND, "Top up tidak ditemukan."));
    }
}
