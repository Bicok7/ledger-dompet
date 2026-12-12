package id.portofolio.ledger.user;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.ledger.AccountRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService implements UserDetailsService {

    private final UserRepository users;
    private final AccountRepository accounts;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository users, AccountRepository accounts, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
    }

    /** Pengguna biasa langsung mendapat dompet bersaldo nol. Admin tidak punya dompet. */
    @Transactional
    public AppUser register(String name, String email, String rawPassword, User.Role role) {
        long id;
        try {
            id = users.insert(email, name, passwordEncoder.encode(rawPassword), role);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("email_taken", HttpStatus.CONFLICT, "Email ini sudah terdaftar. Silakan masuk.");
        }
        if (role == User.Role.USER) {
            accounts.createWallet(id, name);
        }
        return AppUser.of(users.findById(id).orElseThrow());
    }

    @Override
    public AppUser loadUserByUsername(String email) {
        return users.findByEmail(email).map(AppUser::of).orElseThrow(() -> new UsernameNotFoundException(email));
    }
}
