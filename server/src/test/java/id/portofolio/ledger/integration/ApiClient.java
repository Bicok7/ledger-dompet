package id.portofolio.ledger.integration;

import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Klien HTTP kecil untuk test: tidak melempar exception untuk status 4xx/5xx, supaya status bisa diperiksa. */
final class ApiClient {

    private final RestClient http;
    private final JsonMapper json;

    ApiClient(String baseUrl, JsonMapper json) {
        this.http = RestClient.builder().baseUrl(baseUrl).build();
        this.json = json;
    }

    record Response(int status, JsonNode body, org.springframework.http.HttpHeaders headers) {}

    Response get(String path, String token) {
        return send(HttpMethod.GET, path, token, null, Map.of());
    }

    Response post(String path, String token, Object body) {
        return send(HttpMethod.POST, path, token, body, Map.of());
    }

    Response send(HttpMethod method, String path, String token, Object body, Map<String, String> headers) {
        var req = http.method(method).uri(path);
        if (token != null) req = req.header("Authorization", "Bearer " + token);
        for (var h : headers.entrySet()) req = req.header(h.getKey(), h.getValue());
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).body(body);
        ResponseEntity<String> response = req.retrieve().onStatus(s -> true, (q, r) -> {}).toEntity(String.class);
        String text = response.getBody();
        var type = response.getHeaders().getContentType();
        boolean isJson = type != null && type.getSubtype().endsWith("json");
        JsonNode node = isJson && text != null && !text.isBlank() ? json.readTree(text) : json.nullNode();
        return new Response(response.getStatusCode().value(), node, response.getHeaders());
    }
}
