package id.portofolio.ledger.unit;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.common.Rupiah;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RupiahTest {

    @ParameterizedTest
    @CsvSource({
        "0, Rp 0",
        "999, Rp 999",
        "1000, Rp 1.000",
        "1250000, Rp 1.250.000",
        "-150000, −Rp 150.000",
    })
    void formatMemakaiTitikRibuanDanSpasiTidakTerputus(long amount, String expected) {
        // Spasi di nilai harapan ditulis biasa supaya mudah dibaca, lalu diganti spasi tidak terputus.
        assertThat(Rupiah.format(amount)).isEqualTo(expected.replace(' ', ' '));
    }
}
