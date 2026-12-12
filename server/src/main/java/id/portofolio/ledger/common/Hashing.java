package id.portofolio.ledger.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class Hashing {

    private Hashing() {}

    public static String sha256Hex(String value) {
        return digest("SHA-256", value);
    }

    public static String sha512Hex(String value) {
        return digest("SHA-512", value);
    }

    /** Perbandingan waktu-konstan, supaya tanda tangan tidak bisa ditebak dari lama respons. */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String digest(String algorithm, String value) {
        try {
            byte[] hash = MessageDigest.getInstance(algorithm).digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(algorithm + " wajib tersedia di setiap JVM", e);
        }
    }
}
