package id.portofolio.ledger.gateway;

import com.fasterxml.jackson.annotation.JsonProperty;
import id.portofolio.ledger.common.Hashing;
import id.portofolio.ledger.common.PaymentSignature;
import id.portofolio.ledger.common.Rupiah;
import id.portofolio.ledger.config.AppProperties;
import id.portofolio.ledger.config.ServerUrl;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

/** Endpoint "pihak ketiga": API untuk merchant (Basic auth dengan server key) dan halaman bayar untuk pembeli. */
@Controller
public class GatewaySimController {

    private final GatewaySimulator gateway;
    private final ServerUrl serverUrl;
    private final String expectedAuth;

    public GatewaySimController(GatewaySimulator gateway, ServerUrl serverUrl, AppProperties props) {
        this.gateway = gateway;
        this.serverUrl = serverUrl;
        this.expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString((props.gateway().serverKey() + ":").getBytes(StandardCharsets.UTF_8));
    }

    record ChargeRequest(@JsonProperty("order_id") String orderId, @JsonProperty("gross_amount") String grossAmount) {}

    @PostMapping("/gateway-simulasi/api/charge")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> charge(
            @RequestHeader(name = "Authorization", required = false) String auth, @RequestBody ChargeRequest request) {
        requireServerKey(auth);
        long amount;
        try {
            amount = PaymentSignature.parseGrossAmount(request.grossAmount());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "gross_amount tidak valid");
        }
        var charge = gateway.create(request.orderId(), amount);
        var body = new LinkedHashMap<String, Object>();
        body.put("order_id", charge.orderId());
        body.put("transaction_id", charge.transactionId().toString());
        body.put("redirect_url", serverUrl.get() + "/gateway-simulasi/bayar/" + charge.orderId());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @GetMapping("/gateway-simulasi/api/status/{orderId}")
    @ResponseBody
    public Map<String, Object> status(@RequestHeader(name = "Authorization", required = false) String auth, @PathVariable String orderId) {
        requireServerKey(auth);
        var charge = gateway.find(orderId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return gateway.notificationFor(charge);
    }

    @GetMapping("/gateway-simulasi/api/settlement")
    @ResponseBody
    public Map<String, Object> settlement(
            @RequestHeader(name = "Authorization", required = false) String auth,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        requireServerKey(auth);
        List<Map<String, Object>> rows = gateway.settledOn(date).stream()
                .map(c -> Map.<String, Object>of(
                        "order_id", c.orderId(),
                        "transaction_id", c.transactionId().toString(),
                        "gross_amount", PaymentSignature.grossAmount(c.amount()),
                        "settlement_time", PaymentSignature.formatTime(c.settledAt())))
                .toList();
        return Map.of("date", date.toString(), "transactions", rows);
    }

    @GetMapping("/gateway-simulasi/bayar/{orderId}")
    public String paymentPage(@PathVariable String orderId, Model model) {
        var charge = gateway.find(orderId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("charge", charge);
        model.addAttribute("amount", Rupiah.format(charge.amount()));
        return "gateway/bayar";
    }

    @PostMapping("/gateway-simulasi/bayar/{orderId}")
    public String pay(@PathVariable String orderId, @RequestParam String aksi) {
        switch (aksi) {
            case "bayar" -> gateway.pay(orderId, GatewaySimulator.Scenario.NORMAL);
            case "bayar-webhook-hilang" -> gateway.pay(orderId, GatewaySimulator.Scenario.WEBHOOK_HILANG);
            case "bayar-webhook-dobel" -> gateway.pay(orderId, GatewaySimulator.Scenario.WEBHOOK_DOBEL);
            case "batal" -> gateway.cancel(orderId);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        // Kembali ke halaman yang sama, yang kini menampilkan hasilnya. Aplikasi dompet tahu hasilnya dari webhook
        // atau dari cek status, bukan dari halaman ini.
        return "redirect:/gateway-simulasi/bayar/" + orderId;
    }

    private void requireServerKey(String auth) {
        if (!Hashing.constantTimeEquals(expectedAuth, auth)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Server key salah");
        }
    }
}
