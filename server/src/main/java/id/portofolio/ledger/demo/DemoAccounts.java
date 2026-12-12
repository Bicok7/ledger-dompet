package id.portofolio.ledger.demo;

import id.portofolio.ledger.config.AppProperties;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.User;
import id.portofolio.ledger.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class DemoAccounts {

    public static final String USER_EMAIL = "rina@demo.test";
    public static final String ADMIN_EMAIL = "admin@demo.test";

    private final UserRepository users;
    private final boolean enabled;

    public DemoAccounts(UserRepository users, AppProperties props) {
        this.users = users;
        this.enabled = props.demo() != null && props.demo().enabled();
    }

    public boolean enabled() {
        return enabled;
    }

    public AppUser account(User.Role role) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String email = role == User.Role.ADMIN ? ADMIN_EMAIL : USER_EMAIL;
        return users.findByEmail(email).map(AppUser::of).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
