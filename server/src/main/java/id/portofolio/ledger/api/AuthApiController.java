package id.portofolio.ledger.api;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.config.AppProperties;
import id.portofolio.ledger.demo.DemoAccounts;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.User;
import id.portofolio.ledger.user.UserRepository;
import id.portofolio.ledger.user.UserService;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Masuk, daftar, dan keluar untuk aplikasi desktop. Hasil login adalah token sesi, bukan cookie. */
@RestController
@RequestMapping("/api/v1")
public class AuthApiController {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final int PASSWORD_MIN = 10;
    static final List<Long> QUICK_TOPUP_AMOUNTS = List.of(50_000L, 100_000L, 250_000L, 500_000L);

    private final UserService userService;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final ApiTokenService tokens;
    private final DemoAccounts demo;
    private final AppProperties.Limits limits;
    // Dipakai saat email tidak terdaftar, supaya waktu respons sama dengan saat kata sandi salah.
    private final String dummyHash;

    public AuthApiController(
            UserService userService,
            UserRepository users,
            PasswordEncoder passwordEncoder,
            ApiTokenService tokens,
            DemoAccounts demo,
            AppProperties props) {
        this.userService = userService;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.demo = demo;
        this.limits = props.limits();
        this.dummyHash = passwordEncoder.encode("bukan-kata-sandi-siapa-pun");
    }

    /** Info yang dibutuhkan aplikasi sebelum login: apakah akun demo tersedia, dan batas nominal. */
    public record Meta(boolean demoEnabled, AppProperties.Limits limits, List<Long> quickTopupAmounts) {}

    @GetMapping("/meta")
    public Meta meta() {
        return new Meta(demo.enabled(), limits, QUICK_TOPUP_AMOUNTS);
    }

    public record Me(long id, String name, String email, String role) {
        static Me of(AppUser user) {
            return new Me(user.id(), user.name(), user.email(), user.role().name().toLowerCase());
        }
    }

    public record SessionResponse(String token, Instant expiresAt, Me user) {}

    public record LoginBody(String email, String password) {}

    @PostMapping("/auth/login")
    public SessionResponse login(@RequestBody LoginBody body) {
        String email = body.email() == null ? "" : body.email();
        String password = body.password() == null ? "" : body.password();
        Optional<User> user = email.isBlank() ? Optional.empty() : users.findByEmail(email);
        boolean ok = passwordEncoder.matches(password, user.map(User::passwordHash).orElse(dummyHash));
        if (user.isEmpty() || !ok) {
            // Satu pesan untuk email tidak terdaftar maupun kata sandi salah, supaya daftar email tidak bisa ditebak.
            throw new BusinessException("invalid_credentials", HttpStatus.UNAUTHORIZED, "Email atau kata sandi salah.");
        }
        return startSession(AppUser.of(user.get()));
    }

    public record RegisterBody(String name, String email, String password) {}

    @PostMapping("/auth/register")
    public ResponseEntity<SessionResponse> register(@RequestBody RegisterBody body) {
        String name = body.name() == null ? "" : body.name().strip();
        String email = body.email() == null ? "" : body.email().strip();
        String password = body.password() == null ? "" : body.password();

        Map<String, String> errors = new LinkedHashMap<>();
        if (name.isEmpty() || name.length() > 60) errors.put("name", "Isi nama, maksimal 60 karakter.");
        if (!EMAIL.matcher(email).matches()) errors.put("email", "Isi email dengan format nama@domain.com.");
        if (password.length() < PASSWORD_MIN) errors.put("password", "Kata sandi minimal " + PASSWORD_MIN + " karakter.");
        if (!errors.isEmpty()) throw new ApiErrors.InvalidInput(errors);

        try {
            AppUser user = userService.register(name, email, password, User.Role.USER);
            return ResponseEntity.status(HttpStatus.CREATED).body(startSession(user));
        } catch (BusinessException e) {
            if (!"email_taken".equals(e.code())) throw e;
            throw new ApiErrors.InvalidInput(Map.of("email", e.getMessage()));
        }
    }

    public record DemoBody(String role) {}

    /** Masuk tanpa kata sandi ke akun demo. Hanya ada kalau DEMO_ENABLED=true; selain itu 404. */
    @PostMapping("/auth/demo")
    public SessionResponse demoLogin(@RequestBody DemoBody body) {
        return startSession(demo.account("admin".equals(body.role()) ? User.Role.ADMIN : User.Role.USER));
    }

    /** Mencabut token sesi yang dipakai request ini. Token pribadi tidak ikut tercabut. */
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AppUser user, Authentication auth) {
        if (auth.getDetails() instanceof ApiTokenService.Presented token && token.kind() == ApiTokenService.Kind.SESI) {
            tokens.revoke(user.id(), token.id());
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public Me me(@AuthenticationPrincipal AppUser user) {
        return Me.of(user);
    }

    private SessionResponse startSession(AppUser user) {
        var session = tokens.startSession(user.id());
        return new SessionResponse(session.token(), session.expiresAt(), Me.of(user));
    }
}
