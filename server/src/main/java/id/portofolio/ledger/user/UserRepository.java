package id.portofolio.ledger.user;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<User> findByEmail(String email) {
        return jdbc.sql("SELECT * FROM users WHERE lower(email) = lower(:email)")
                .param("email", email.strip())
                .query(UserRepository::map)
                .optional();
    }

    public Optional<User> findById(long id) {
        return jdbc.sql("SELECT * FROM users WHERE id = :id").param("id", id).query(UserRepository::map).optional();
    }

    public long insert(String email, String name, String passwordHash, User.Role role) {
        return jdbc.sql("""
                        INSERT INTO users (email, name, password_hash, role)
                        VALUES (:email, :name, :hash, :role)
                        RETURNING id""")
                .param("email", email.strip())
                .param("name", name.strip())
                .param("hash", passwordHash)
                .param("role", role.name())
                .query(Long.class)
                .single();
    }

    static User map(ResultSet rs, int row) throws SQLException {
        return new User(
                rs.getLong("id"),
                rs.getString("email"),
                rs.getString("name"),
                rs.getString("password_hash"),
                User.Role.valueOf(rs.getString("role")),
                rs.getTimestamp("created_at").toInstant());
    }
}
