package id.portofolio.ledger.api;

import id.portofolio.ledger.common.Hashing;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.UserRepository;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Token untuk API. Ada dua jenis: token sesi (dibuat saat login di aplikasi desktop, berlaku 30 hari)
 * dan token pribadi (dibuat pengguna untuk skrip, berlaku sampai dicabut). Yang disimpan hanya hash-nya,
 * jadi bocornya database tidak membocorkan token.
 */
@Service
public class ApiTokenService {

    static final Duration SESSION_TTL = Duration.ofDays(30);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final UserRepository users;
    private final Clock clock;

    public ApiTokenService(JdbcClient jdbc, UserRepository users, Clock clock) {
        this.jdbc = jdbc;
        this.users = users;
        this.clock = clock;
    }

    public enum Kind {
        PRIBADI("ldk_"),
        SESI("lds_");

        final String prefix;

        Kind(String prefix) {
            this.prefix = prefix;
        }
    }

    public record Token(long id, String name, String prefix, Instant createdAt, Instant lastUsedAt) {}

    public record Session(String token, Instant expiresAt) {}

    /** Token yang dipakai request ini. Disimpan sebagai detail autentikasi supaya logout bisa mencabut token yang tepat. */
    public record Presented(long id, Kind kind) {}

    public record Authenticated(AppUser user, Presented token) {}

    /** @return token utuh. Hanya ditampilkan sekali; setelah itu tidak bisa dilihat lagi. */
    public String create(long userId, String name) {
        return insert(userId, name.strip(), Kind.PRIBADI, null);
    }

    public Session startSession(long userId) {
        Instant expiresAt = clock.instant().plus(SESSION_TTL);
        return new Session(insert(userId, "Aplikasi desktop", Kind.SESI, expiresAt), expiresAt);
    }

    private String insert(long userId, String name, Kind kind, Instant expiresAt) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = kind.prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("""
                        INSERT INTO api_tokens (user_id, name, token_hash, prefix, kind, expires_at)
                        VALUES (:user, :name, :hash, :prefix, :kind, :expires)""")
                .param("user", userId)
                .param("name", name)
                .param("hash", Hashing.sha256Hex(token))
                .param("prefix", token.substring(0, kind.prefix.length() + 6))
                .param("kind", kind.name())
                .param("expires", expiresAt == null ? null : Timestamp.from(expiresAt))
                .update();
        return token;
    }

    /** Hanya token pribadi. Token sesi tidak perlu dikelola pengguna. */
    public List<Token> active(long userId) {
        return jdbc.sql("""
                        SELECT * FROM api_tokens
                         WHERE user_id = :user AND kind = 'PRIBADI' AND revoked_at IS NULL
                         ORDER BY id DESC""")
                .param("user", userId)
                .query((rs, i) -> {
                    Timestamp used = rs.getTimestamp("last_used_at");
                    return new Token(
                            rs.getLong("id"),
                            rs.getString("name"),
                            rs.getString("prefix"),
                            rs.getTimestamp("created_at").toInstant(),
                            used == null ? null : used.toInstant());
                })
                .list();
    }

    /** @return false kalau token tidak ada, bukan milik pengguna ini, atau sudah dicabut. */
    public boolean revoke(long userId, long tokenId) {
        return jdbc.sql("UPDATE api_tokens SET revoked_at = :now WHERE id = :id AND user_id = :user AND revoked_at IS NULL")
                .param("now", Timestamp.from(clock.instant()))
                .param("id", tokenId)
                .param("user", userId)
                .update() == 1;
    }

    public Optional<Authenticated> authenticate(String token) {
        if (token == null || !(token.startsWith(Kind.PRIBADI.prefix) || token.startsWith(Kind.SESI.prefix))) {
            return Optional.empty();
        }
        Timestamp now = Timestamp.from(clock.instant());
        record Row(long id, long userId, Kind kind) {}
        Optional<Row> row = jdbc.sql("""
                        UPDATE api_tokens SET last_used_at = :now
                         WHERE token_hash = :hash AND revoked_at IS NULL AND (expires_at IS NULL OR expires_at > :now)
                        RETURNING id, user_id, kind""")
                .param("now", now)
                .param("hash", Hashing.sha256Hex(token))
                .query((rs, i) -> new Row(rs.getLong("id"), rs.getLong("user_id"), Kind.valueOf(rs.getString("kind"))))
                .optional();
        return row.flatMap(r -> users.findById(r.userId())
                .map(u -> new Authenticated(AppUser.of(u), new Presented(r.id(), r.kind()))));
    }
}
