package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.api.ApiTokenService;
import id.portofolio.ledger.user.AppUser;
import id.portofolio.ledger.user.User;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.json.JsonMapper;

/** Login, sesi, hak akses, CORS untuk aplikasi desktop, dan keamanan halaman bayar gateway. */
class ApiSecurityIT extends IntegrationTest {

    private static final String PASSWORD = "kata-sandi-panjang";

    @Autowired
    ApiTokenService tokens;

    @Autowired
    JsonMapper json;

    private ApiClient api;

    @BeforeEach
    void client() {
        api = new ApiClient(baseUrl(), json);
    }

    private String login(AppUser user) {
        var response = api.post("/api/v1/auth/login", null, Map.of("email", user.email(), "password", PASSWORD));
        assertThat(response.status()).isEqualTo(200);
        return response.body().get("token").asString();
    }

    @Test
    void loginMenghasilkanTokenSesiYangBisaDipakai() {
        AppUser user = newUser("Masuk Benar");

        var response = api.post("/api/v1/auth/login", null, Map.of("email", user.email().toUpperCase(), "password", PASSWORD));

        assertThat(response.status()).isEqualTo(200);
        String token = response.body().get("token").asString();
        assertThat(token).startsWith("lds_");
        assertThat(response.body().get("user").get("role").asString()).isEqualTo("user");
        assertThat(response.body().get("expires_at").asString()).isNotBlank();
        assertThat(api.get("/api/v1/me", token).body().get("email").asString()).isEqualTo(user.email());
    }

    @Test
    void kataSandiSalahDanEmailTidakTerdaftarDijawabSama() {
        AppUser user = newUser("Salah Sandi");

        var wrongPassword = api.post("/api/v1/auth/login", null, Map.of("email", user.email(), "password", "bukan-ini-sandinya"));
        var unknownEmail = api.post("/api/v1/auth/login", null, Map.of("email", "tidak.ada@test.local", "password", PASSWORD));

        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(unknownEmail.status()).isEqualTo(401);
        assertThat(wrongPassword.body().get("code").asString()).isEqualTo("invalid_credentials");
        assertThat(wrongPassword.body().get("detail")).isEqualTo(unknownEmail.body().get("detail"));
    }

    @Test
    void logoutMencabutTokenSesiTapiTidakTokenPribadi() {
        AppUser user = newUser("Keluar");
        String session = login(user);
        String personal = tokens.create(user.id(), "skrip");

        assertThat(api.post("/api/v1/auth/logout", session, null).status()).isEqualTo(204);

        assertThat(api.get("/api/v1/balance", session).status()).isEqualTo(401);
        assertThat(api.get("/api/v1/balance", personal).status()).isEqualTo(200);
    }

    @Test
    void tokenSesiKedaluwarsaDitolak() {
        AppUser user = newUser("Kedaluwarsa");
        String session = login(user);
        jdbc.sql("UPDATE api_tokens SET expires_at = now() - interval '1 minute' WHERE user_id = :user AND kind = 'SESI'")
                .param("user", user.id())
                .update();

        assertThat(api.get("/api/v1/balance", session).status()).isEqualTo(401);
    }

    @Test
    void pendaftaranMembuatDompetKosongDanLangsungMasuk() {
        String email = "baru." + System.nanoTime() + "@test.local";

        var created = api.post("/api/v1/auth/register", null, Map.of("name", "Pengguna Baru", "email", email, "password", PASSWORD));

        assertThat(created.status()).isEqualTo(201);
        String token = created.body().get("token").asString();
        assertThat(api.get("/api/v1/balance", token).body().get("balance").asLong()).isZero();

        // Email yang sama dengan huruf besar tetap dianggap sudah terdaftar.
        var again = api.post("/api/v1/auth/register", null, Map.of("name", "Lain", "email", email.toUpperCase(), "password", PASSWORD));
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body().get("errors").get("email").asString()).contains("sudah terdaftar");
    }

    @Test
    void pendaftaranTidakValidMenandaiSetiapField() {
        var response = api.post("/api/v1/auth/register", null, Map.of("name", " ", "email", "bukan-email", "password", "pendek"));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body().get("code").asString()).isEqualTo("invalid_input");
        assertThat(response.body().get("errors").propertyNames()).containsExactlyInAnyOrder("name", "email", "password");
    }

    @Test
    void loginDemoTidakAdaKalauDemoDimatikan() {
        assertThat(api.get("/api/v1/meta", null).body().get("demo_enabled").asBoolean()).isFalse();
        assertThat(api.post("/api/v1/auth/demo", null, Map.of("role", "user")).status()).isEqualTo(404);
    }

    @Test
    void penggunaBiasaTidakBisaMemakaiApiAdmin() {
        String userToken = login(newUser("Bukan Admin"));
        AppUser admin = users.register("Admin Uji", "admin." + System.nanoTime() + "@test.local", PASSWORD, User.Role.ADMIN);

        var denied = api.get("/api/v1/admin/ledger", userToken);
        assertThat(denied.status()).isEqualTo(403);
        assertThat(denied.body().get("code").asString()).isEqualTo("forbidden");
        assertThat(api.get("/api/v1/admin/ledger", login(admin)).status()).isEqualTo(200);
    }

    @Test
    void tokenPribadiTidakBisaMembuatTokenBaru() {
        AppUser user = newUser("Token Bocor");
        String personal = tokens.create(user.id(), "skrip");
        String session = login(user);

        var denied = api.post("/api/v1/tokens", personal, Map.of("name", "token kedua"));
        assertThat(denied.status()).isEqualTo(403);
        assertThat(denied.body().get("code").asString()).isEqualTo("session_required");

        var created = api.post("/api/v1/tokens", session, Map.of("name", "token kedua"));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body().get("token").asString()).startsWith("ldk_");
        // Daftar hanya berisi token pribadi, tanpa token sesi aplikasi.
        assertThat(api.get("/api/v1/tokens", session).body()).hasSize(2);
    }

    @Test
    void corsHanyaUntukOriginAplikasiDesktop() {
        var allowed = api.send(HttpMethod.OPTIONS, "/api/v1/transfers", null, null, Map.of(
                "Origin", "http://tauri.localhost",
                "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "authorization,content-type,idempotency-key"));
        assertThat(allowed.status()).isEqualTo(200);
        assertThat(allowed.headers().getAccessControlAllowOrigin()).isEqualTo("http://tauri.localhost");

        var other = api.send(HttpMethod.OPTIONS, "/api/v1/transfers", null, null, Map.of(
                "Origin", "https://situs-lain.example",
                "Access-Control-Request-Method", "POST"));
        assertThat(other.status()).isEqualTo(403);
        assertThat(other.headers().getAccessControlAllowOrigin()).isNull();
    }

    @Test
    void halamanBayarGatewayButuhTokenCsrfDanPunyaCsp() throws Exception {
        AppUser user = newUser("Gateway Csrf");
        String orderId = api.post("/api/v1/topups", login(user), Map.of("amount", 25_000)).body().get("order_id").asString();
        var http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        URI page = URI.create(baseUrl() + "/gateway-simulasi/bayar/" + orderId);

        var get = http.send(HttpRequest.newBuilder(page).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(get.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(csp -> {
            assertThat(csp).contains("default-src 'none'");
            assertThat(csp).doesNotContain("unsafe-inline");
        });

        var withoutCsrf = http.send(form(page, Map.of("aksi", "batal")), HttpResponse.BodyHandlers.ofString());
        assertThat(withoutCsrf.statusCode()).isEqualTo(403);

        var csrf = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(get.body());
        assertThat(csrf.find()).isTrue();
        var cancel = http.send(form(page, Map.of("aksi", "batal", "_csrf", csrf.group(1))), HttpResponse.BodyHandlers.ofString());
        assertThat(cancel.statusCode()).isEqualTo(302);
        assertThat(gateway.find(orderId).orElseThrow().status()).isEqualTo("cancel");
    }

    @Test
    void alamatSelainApiDanGatewayDitutup() {
        assertThat(api.get("/admin", null).status()).isEqualTo(403);
        assertThat(api.get("/api/v1/transactions/" + UUID.randomUUID(), null).status()).isEqualTo(401);
    }

    private static HttpRequest form(URI uri, Map<String, String> fields) {
        String body = String.join("&", fields.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .toList());
        return HttpRequest.newBuilder(uri)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }
}
