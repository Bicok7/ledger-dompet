package id.portofolio.ledger.ledger;

import id.portofolio.ledger.config.AppProperties;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private final JdbcClient jdbc;
    private final long walletMax;

    public AccountRepository(JdbcClient jdbc, AppProperties props) {
        this.jdbc = jdbc;
        this.walletMax = props.limits().walletMax();
    }

    public long createWallet(long userId, String ownerName) {
        return jdbc.sql("""
                        INSERT INTO accounts (code, name, type, user_id, max_balance)
                        VALUES (:code, :name, 'KEWAJIBAN', :userId, :max)
                        RETURNING id""")
                .param("code", "dompet:" + userId)
                .param("name", "Dompet " + ownerName.strip())
                .param("userId", userId)
                .param("max", walletMax)
                .query(Long.class)
                .single();
    }

    public Optional<Account> findWalletByUserId(long userId) {
        return jdbc.sql("SELECT * FROM accounts WHERE user_id = :userId")
                .param("userId", userId)
                .query(AccountRepository::map)
                .optional();
    }

    public Account getByCode(String code) {
        return jdbc.sql("SELECT * FROM accounts WHERE code = :code")
                .param("code", code)
                .query(AccountRepository::map)
                .single();
    }

    public List<Account> findAll() {
        return jdbc.sql("SELECT * FROM accounts ORDER BY type, id").query(AccountRepository::map).list();
    }

    /**
     * Mengunci akun-akun yang akan diubah. Urutan kunci selalu menurut id, sehingga transfer A ke B dan B ke A
     * yang berjalan bersamaan mengunci dalam urutan yang sama dan tidak saling menunggu (deadlock).
     */
    public List<Account> lockForUpdate(Collection<Long> ids) {
        return jdbc.sql("SELECT * FROM accounts WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids", ids)
                .query(AccountRepository::map)
                .list();
    }

    void updateBalance(long accountId, long balance) {
        jdbc.sql("UPDATE accounts SET balance = :balance WHERE id = :id")
                .param("balance", balance)
                .param("id", accountId)
                .update();
    }

    static Account map(ResultSet rs, int row) throws SQLException {
        long userId = rs.getLong("user_id");
        Long user = rs.wasNull() ? null : userId;
        long max = rs.getLong("max_balance");
        Long maxBalance = rs.wasNull() ? null : max;
        return new Account(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                Account.Type.valueOf(rs.getString("type")),
                user,
                rs.getLong("balance"),
                rs.getBoolean("allow_negative"),
                maxBalance);
    }
}
