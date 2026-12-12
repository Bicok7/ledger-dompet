package id.portofolio.ledger.user;

import java.time.Instant;

public record User(long id, String email, String name, String passwordHash, Role role, Instant createdAt) {

    public enum Role {
        USER,
        ADMIN
    }
}
