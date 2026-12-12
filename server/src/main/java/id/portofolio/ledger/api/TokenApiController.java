package id.portofolio.ledger.api;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.user.AppUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Token API pribadi untuk skrip. Hanya bisa dikelola dari sesi aplikasi: token pribadi yang bocor
 * tidak bisa dipakai untuk membuat token baru.
 */
@RestController
@RequestMapping("/api/v1/tokens")
public class TokenApiController {

    private static final int NAME_MAX = 40;

    private final ApiTokenService tokens;
    private final Clock clock;

    public TokenApiController(ApiTokenService tokens, Clock clock) {
        this.tokens = tokens;
        this.clock = clock;
    }

    @GetMapping
    public List<ApiTokenService.Token> list(@AuthenticationPrincipal AppUser user, Authentication auth) {
        requireSession(auth);
        return tokens.active(user.id());
    }

    public record CreateBody(String name) {}

    /** @param token token utuh, hanya dikirim sekali di respons ini */
    public record Created(String name, String token, Instant createdAt) {}

    @PostMapping
    public ResponseEntity<Created> create(@AuthenticationPrincipal AppUser user, Authentication auth, @RequestBody CreateBody body) {
        requireSession(auth);
        String name = body.name() == null ? "" : body.name().strip();
        if (name.isEmpty() || name.length() > NAME_MAX) {
            throw new ApiErrors.InvalidInput(Map.of("name", "Beri nama token, maksimal " + NAME_MAX + " karakter. Contoh: skrip laporan bulanan."));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(name, tokens.create(user.id(), name), clock.instant()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal AppUser user, Authentication auth, @PathVariable long id) {
        requireSession(auth);
        if (!tokens.revoke(user.id(), id)) {
            throw new BusinessException("token_not_found", HttpStatus.NOT_FOUND, "Token tidak ditemukan atau sudah dicabut.");
        }
        return ResponseEntity.noContent().build();
    }

    private static void requireSession(Authentication auth) {
        if (!(auth.getDetails() instanceof ApiTokenService.Presented token && token.kind() == ApiTokenService.Kind.SESI)) {
            throw new BusinessException("session_required", HttpStatus.FORBIDDEN, "Token API hanya bisa dikelola dari aplikasi Ledger Dompet.");
        }
    }
}
