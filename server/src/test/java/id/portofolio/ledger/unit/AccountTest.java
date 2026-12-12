package id.portofolio.ledger.unit;

import static org.assertj.core.api.Assertions.assertThat;

import id.portofolio.ledger.ledger.Account;
import id.portofolio.ledger.ledger.Side;
import org.junit.jupiter.api.Test;

class AccountTest {

    private static Account of(Account.Type type) {
        return new Account(1, "x", "x", type, null, 0, false, null);
    }

    @Test
    void akunAsetBertambahDiDebit() {
        assertThat(of(Account.Type.ASET).delta(Side.D, 100)).isEqualTo(100);
        assertThat(of(Account.Type.ASET).delta(Side.K, 100)).isEqualTo(-100);
    }

    @Test
    void dompetPenggunaBertambahDiKredit() {
        // Dompet adalah kewajiban platform: uang pengguna yang dipegang platform.
        assertThat(of(Account.Type.KEWAJIBAN).delta(Side.K, 100)).isEqualTo(100);
        assertThat(of(Account.Type.KEWAJIBAN).delta(Side.D, 100)).isEqualTo(-100);
    }
}
