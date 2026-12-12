package id.portofolio.ledger.config;

import id.portofolio.ledger.api.ApiTokenFilter;
import id.portofolio.ledger.api.ApiTokenService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    // Halaman yang dilayani server tinggal halaman bayar gateway simulasi. Tanpa skrip sama sekali.
    private static final String CSP = "default-src 'none'; style-src 'self'; font-src 'self'; img-src 'self'; "
            + "form-action 'self'; frame-ancestors 'none'; base-uri 'none'";

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /**
     * Aplikasi desktop berjalan di WebView dengan origin sendiri ({@code http://tauri.localhost} di Windows,
     * {@code tauri://localhost} di macOS dan Linux), jadi panggilan ke API adalah request lintas origin.
     * Tidak memakai cookie, sehingga allowCredentials tetap false.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") List<String> origins) {
        var config = new CorsConfiguration();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "DELETE"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        config.setExposedHeaders(List.of("Idempotent-Replayed"));
        config.setMaxAge(3600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/**", config);
        return source;
    }

    /** API: tanpa sesi dan tanpa CSRF, karena autentikasinya lewat header, bukan cookie. */
    @Bean
    @Order(1)
    SecurityFilterChain apiChain(HttpSecurity http, ApiTokenService tokens) throws Exception {
        http.securityMatcher("/api/**", "/gateway-simulasi/api/**")
                .authorizeHttpRequests(auth -> auth
                        // Webhook dan API gateway punya pemeriksaan sendiri: tanda tangan dan server key.
                        .requestMatchers("/api/webhooks/**", "/gateway-simulasi/api/**").permitAll()
                        .requestMatchers("/api/v1/meta", "/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/demo").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .addFilterBefore(new ApiTokenFilter(tokens), UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) -> problem(response, HttpStatus.UNAUTHORIZED,
                                "unauthorized", "Sesi berakhir atau token tidak valid. Masuk lagi, atau sertakan header Authorization: Bearer <token>."))
                        .accessDeniedHandler((request, response, ex) -> problem(response, HttpStatus.FORBIDDEN,
                                "forbidden", "Fitur ini hanya untuk admin.")));
        return http.build();
    }

    /** Sisanya: halaman bayar gateway simulasi (form biasa, jadi CSRF tetap aktif), aset statis, dan health check. */
    @Bean
    @Order(2)
    SecurityFilterChain webChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/index.html", "/gateway.css", "/favicon.svg",
                                "/gateway-simulasi/**", "/actuator/health/**", "/error")
                        .permitAll()
                        .anyRequest().denyAll())
                .headers(h -> h.contentSecurityPolicy(csp -> csp.policyDirectives(CSP)));
        return http.build();
    }

    private static void problem(HttpServletResponse response, HttpStatus status, String code, String detail) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("""
                {"type":"about:blank","title":"%s","status":%d,"code":"%s","detail":"%s"}"""
                .formatted(status.getReasonPhrase(), status.value(), code, detail));
    }
}
