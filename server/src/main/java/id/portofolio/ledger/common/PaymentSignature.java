package id.portofolio.ledger.common;

import id.portofolio.ledger.config.ClockConfig;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Format notifikasi pembayaran yang dipakai gateway simulasi dan penerima webhook.
 * Mengikuti pola notifikasi HTTP Midtrans, supaya mudah diganti ke sandbox sungguhan:
 * {@code signature_key = SHA512(order_id + status_code + gross_amount + server_key)}.
 */
public final class PaymentSignature {

    /** Waktu di notifikasi ditulis tanpa zona, dalam WIB. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private PaymentSignature() {}

    public static String sign(String orderId, String statusCode, String grossAmount, String serverKey) {
        return Hashing.sha512Hex(orderId + statusCode + grossAmount + serverKey);
    }

    public static boolean verify(String orderId, String statusCode, String grossAmount, String serverKey, String signature) {
        return Hashing.constantTimeEquals(sign(orderId, statusCode, grossAmount, serverKey), signature);
    }

    /** 150000 → "150000.00", seperti gross_amount di notifikasi. */
    public static String grossAmount(long amount) {
        return amount + ".00";
    }

    /** "150000.00" → 150000. Pecahan selain .00 ditolak karena rupiah di sistem ini selalu utuh. */
    public static long parseGrossAmount(String value) {
        if (value == null || !value.matches("\\d{1,15}(\\.00?)?")) {
            throw new IllegalArgumentException("gross_amount tidak valid: " + value);
        }
        int dot = value.indexOf('.');
        return Long.parseLong(dot < 0 ? value : value.substring(0, dot));
    }

    public static String formatTime(Instant instant) {
        return TIME.format(instant.atZone(ClockConfig.ZONE));
    }

    public static Instant parseTime(String value) {
        if (value == null) throw new IllegalArgumentException("Waktu kosong");
        return LocalDateTime.parse(value, TIME).atZone(ClockConfig.ZONE).toInstant();
    }
}
