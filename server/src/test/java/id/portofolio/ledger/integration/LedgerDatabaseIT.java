package id.portofolio.ledger.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.portofolio.ledger.user.AppUser;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Jaring pengaman di level database. Test ini sengaja menulis SQL langsung, melewati LedgerService,
 * untuk membuktikan bahwa kesalahan di kode aplikasi pun tidak bisa merusak buku besar.
 */
class LedgerDatabaseIT extends IntegrationTest {

    @Autowired
    TransactionTemplate tx;

    private long walletId(AppUser user) {
        return accounts.findWalletByUserId(user.id()).orElseThrow().id();
    }

    private void insertJournal(UUID id) {
        jdbc.sql("INSERT INTO journals (id, kind, description, occurred_at) VALUES (:id, 'TRANSFER', 'uji', now())")
                .param("id", id)
                .update();
    }

    private void insertEntry(UUID journal, long account, String side, long amount) {
        jdbc.sql("INSERT INTO entries (journal_id, account_id, side, amount, balance_after) VALUES (:j, :a, :s, :amt, 0)")
                .param("j", journal)
                .param("a", account)
                .param("s", side)
                .param("amt", amount)
                .update();
    }

    @Test
    void jurnalYangTidakSeimbangDitolakSaatCommit() {
        AppUser a = newUser("Seimbang A");
        AppUser b = newUser("Seimbang B");
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                    insertJournal(id);
                    insertEntry(id, walletId(a), "D", 10_000);
                    insertEntry(id, walletId(b), "K", 9_999);
                }))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining("tidak seimbang");

        Long count = jdbc.sql("SELECT count(*) FROM journals WHERE id = :id").param("id", id).query(Long.class).single();
        assertThat(count).isZero();
    }

    @Test
    void jurnalTanpaPasanganDitolak() {
        AppUser a = newUser("Satu Baris");
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                    insertJournal(id);
                    insertEntry(id, walletId(a), "K", 5_000);
                }))
                .rootCause()
                .hasMessageContaining("tidak seimbang");

        UUID empty = UUID.randomUUID();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> insertJournal(empty))).rootCause().hasMessageContaining("0 baris");
    }

    @Test
    void barisJurnalTidakBisaDiubahAtauDihapus() {
        AppUser a = newUser("Append Only");
        fund(a, 50_000);

        assertThatThrownBy(() -> jdbc.sql("UPDATE entries SET amount = amount + 1 WHERE account_id = :a").param("a", walletId(a)).update())
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM entries WHERE account_id = :a").param("a", walletId(a)).update())
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("UPDATE journals SET description = 'diubah' WHERE created_by = :u").param("u", a.id()).update())
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE entries CASCADE").update()).rootCause().hasMessageContaining("append-only");
        assertThat(balance(a)).isEqualTo(50_000);
    }

    @Test
    void saldoDompetTidakBisaMinusWalauDiubahLangsung() {
        AppUser a = newUser("Tidak Minus");
        assertThatThrownBy(() -> jdbc.sql("UPDATE accounts SET balance = -1 WHERE id = :id").param("id", walletId(a)).update())
                .rootCause().hasMessageContaining("balance_not_negative");
    }
}
