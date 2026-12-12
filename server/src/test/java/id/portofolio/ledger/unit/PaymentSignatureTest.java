package id.portofolio.ledger.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.portofolio.ledger.common.Hashing;
import id.portofolio.ledger.common.PaymentSignature;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentSignatureTest {

    private static final String KEY = "kunci-rahasia";

    @Test
    void tandaTanganAdalahSha512DariGabunganField() {
        String expected = Hashing.sha512Hex("TOPUP-1" + "200" + "150000.00" + KEY);
        assertThat(PaymentSignature.sign("TOPUP-1", "200", "150000.00", KEY)).isEqualTo(expected).hasSize(128);
    }

    @Test
    void verifikasiGagalKalauSalahSatuFieldDiubah() {
        String sig = PaymentSignature.sign("TOPUP-1", "200", "150000.00", KEY);
        assertThat(PaymentSignature.verify("TOPUP-1", "200", "150000.00", KEY, sig)).isTrue();
        assertThat(PaymentSignature.verify("TOPUP-1", "200", "1500000.00", KEY, sig)).isFalse();
        assertThat(PaymentSignature.verify("TOPUP-2", "200", "150000.00", KEY, sig)).isFalse();
        assertThat(PaymentSignature.verify("TOPUP-1", "201", "150000.00", KEY, sig)).isFalse();
        assertThat(PaymentSignature.verify("TOPUP-1", "200", "150000.00", "kunci-lain", sig)).isFalse();
        assertThat(PaymentSignature.verify("TOPUP-1", "200", "150000.00", KEY, null)).isFalse();
    }

    @Test
    void grossAmountHanyaMenerimaRupiahUtuh() {
        assertThat(PaymentSignature.parseGrossAmount("150000.00")).isEqualTo(150_000);
        assertThat(PaymentSignature.parseGrossAmount("150000")).isEqualTo(150_000);
        assertThatThrownBy(() -> PaymentSignature.parseGrossAmount("150000.50")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PaymentSignature.parseGrossAmount("-1.00")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PaymentSignature.parseGrossAmount(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void waktuNotifikasiDibacaSebagaiWib() {
        // 23.59 WIB tanggal 28 = 16.59 UTC. Penting untuk rekonsiliasi: pembayaran ini milik tanggal 28, bukan 29.
        assertThat(PaymentSignature.parseTime("2026-11-28 23:59:30")).isEqualTo(Instant.parse("2026-11-28T16:59:30Z"));
        assertThat(PaymentSignature.formatTime(Instant.parse("2026-11-28T16:59:30Z"))).isEqualTo("2026-11-28 23:59:30");
    }
}
