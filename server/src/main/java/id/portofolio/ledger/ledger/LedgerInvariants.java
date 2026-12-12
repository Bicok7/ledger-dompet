package id.portofolio.ledger.ledger;

import id.portofolio.ledger.common.Rupiah;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Pemeriksaan yang harus selalu benar di buku besar. Dijalankan setiap rekonsiliasi, di halaman admin,
 * dan di akhir setiap test konkurensi. Daftar kosong berarti semuanya cocok.
 */
@Component
public class LedgerInvariants {

    private final JdbcClient jdbc;

    public LedgerInvariants(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Totals(long debit, long credit, long walletSum, long gatewayCash) {}

    public Totals totals() {
        return jdbc.sql("""
                        SELECT (SELECT coalesce(sum(amount), 0) FROM entries WHERE side = 'D') AS debit,
                               (SELECT coalesce(sum(amount), 0) FROM entries WHERE side = 'K') AS credit,
                               (SELECT coalesce(sum(balance), 0) FROM accounts WHERE user_id IS NOT NULL) AS wallets,
                               (SELECT balance FROM accounts WHERE code = :cash) AS cash""")
                .param("cash", Account.GATEWAY_CASH)
                .query((rs, i) -> new Totals(rs.getLong("debit"), rs.getLong("credit"), rs.getLong("wallets"), rs.getLong("cash")))
                .single();
    }

    public List<String> violations() {
        List<String> problems = new ArrayList<>();

        Totals t = totals();
        if (t.debit() != t.credit()) {
            problems.add("Total debit " + Rupiah.format(t.debit()) + " tidak sama dengan total kredit " + Rupiah.format(t.credit()) + ".");
        }

        jdbc.sql("""
                        SELECT journal_id FROM entries GROUP BY journal_id
                        HAVING sum(amount) FILTER (WHERE side = 'D') IS DISTINCT FROM sum(amount) FILTER (WHERE side = 'K')
                        LIMIT 20""")
                .query((rs, i) -> rs.getString(1))
                .list()
                .forEach(id -> problems.add("Jurnal " + id + " tidak seimbang."));

        // Saldo tersimpan harus sama dengan saldo yang dihitung ulang dari seluruh baris jurnal.
        jdbc.sql("""
                        SELECT a.code, a.balance,
                               coalesce(sum(CASE WHEN (a.type = 'ASET') = (e.side = 'D') THEN e.amount ELSE -e.amount END), 0) AS computed
                          FROM accounts a LEFT JOIN entries e ON e.account_id = a.id
                         GROUP BY a.id
                        HAVING a.balance <> coalesce(sum(CASE WHEN (a.type = 'ASET') = (e.side = 'D') THEN e.amount ELSE -e.amount END), 0)
                         LIMIT 20""")
                .query((rs, i) -> "Saldo " + rs.getString("code") + " tersimpan " + Rupiah.format(rs.getLong("balance"))
                        + ", dihitung dari jurnal " + Rupiah.format(rs.getLong("computed")) + ".")
                .list()
                .forEach(problems::add);

        // Hanya ada top-up dan transfer, jadi semua uang di dompet pengguna harus sama dengan kas di gateway.
        if (t.walletSum() != t.gatewayCash()) {
            problems.add("Total saldo dompet " + Rupiah.format(t.walletSum()) + " tidak sama dengan kas di gateway "
                    + Rupiah.format(t.gatewayCash()) + ".");
        }

        Long negative = jdbc.sql("SELECT count(*) FROM accounts WHERE NOT allow_negative AND balance < 0").query(Long.class).single();
        if (negative > 0) problems.add(negative + " akun bersaldo negatif.");

        return problems;
    }
}
