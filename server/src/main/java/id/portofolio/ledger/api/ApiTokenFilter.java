package id.portofolio.ledger.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Membaca {@code Authorization: Bearer <token>}. Sengaja bukan bean Spring: kalau bean, Spring Boot ikut
 * mendaftarkannya untuk semua request, termasuk halaman gateway simulasi yang tidak memakai token.
 */
public class ApiTokenFilter extends OncePerRequestFilter {

    private final ApiTokenService tokens;

    public ApiTokenFilter(ApiTokenService tokens) {
        this.tokens = tokens;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            tokens.authenticate(header.substring("Bearer ".length()).strip()).ifPresent(found -> {
                var auth = UsernamePasswordAuthenticationToken.authenticated(found.user(), null, found.user().getAuthorities());
                auth.setDetails(found.token());
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(auth);
                SecurityContextHolder.setContext(context);
            });
        }
        chain.doFilter(request, response);
    }
}
