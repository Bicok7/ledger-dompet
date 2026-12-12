package id.portofolio.ledger.user;

import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/** Pengguna yang sedang login lewat token API. */
public record AppUser(long id, String email, String name, User.Role role, String passwordHash) implements UserDetails {

    public static AppUser of(User user) {
        return new AppUser(user.id(), user.email(), user.name(), user.role(), user.passwordHash());
    }

    public boolean isAdmin() {
        return role == User.Role.ADMIN;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public String toString() {
        // Tanpa hash kata sandi, supaya tidak ikut tercetak di log.
        return "AppUser[id=" + id + ", role=" + role + "]";
    }
}
