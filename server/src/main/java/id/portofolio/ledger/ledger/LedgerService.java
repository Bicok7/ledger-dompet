package id.portofolio.ledger.ledger;

import id.portofolio.ledger.common.BusinessException;
import id.portofolio.ledger.common.Rupiah;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.Assert;

/**
 * Satu-satunya jalan untuk mengubah saldo. Setiap perubahan adalah jurnal double-entry:
 * total debit sama dengan total kredit, dan baris jurnal tidak pernah diubah atau dihapus.
 */
@Service
public class LedgerService {

    private final JdbcClient jdbc;
    private final AccountRepository accounts;

    public LedgerService(JdbcClient jdbc, AccountRepository accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    /**
     * Membukukan jurnal di dalam transaksi pemanggil. Sengaja tidak memakai {@code @Transactional}:
     * penolakan seperti saldo kurang dilempar sebelum ada yang ditulis, dan pemanggil (misalnya
     * penyimpan idempotency key) masih perlu meng-commit transaksinya setelah menangkap penolakan itu.
     * Dengan {@code @Transactional} di sini, Spring akan menandai transaksi itu rollback-only.
     */
    public UUID post(JournalDraft draft) {
        Assert.state(TransactionSynchronizationManager.isActualTransactionActive(), "LedgerService.post butuh transaksi");
        Assert.isTrue(draft.lines().size() >= 2, "Jurnal butuh minimal dua baris");
        Assert.isTrue(draft.total(Side.D) == draft.total(Side.K), "Jurnal tidak seimbang");

        var ids = draft.lines().stream().map(JournalDraft.Line::accountId).distinct().toList();
        Map<Long, Account> locked = new HashMap<>();
        for (Account a : accounts.lockForUpdate(ids)) locked.put(a.id(), a);
        Assert.isTrue(locked.size() == ids.size(), "Akun tidak ditemukan");

        // Saldo baru dihitung dulu untuk semua baris, baru ditulis. Penolakan tidak meninggalkan tulisan apa pun.
        Map<Long, Long> balances = new HashMap<>();
        locked.forEach((id, a) -> balances.put(id, a.balance()));
        long[] after = new long[draft.lines().size()];
        for (int i = 0; i < draft.lines().size(); i++) {
            var line = draft.lines().get(i);
            Account account = locked.get(line.accountId());
            long before = balances.get(account.id());
            long next = Math.addExact(before, account.delta(line.side(), line.amount()));
            if (next < 0 && !account.allowNegative()) {
                throw new BusinessException(
                        "insufficient_balance",
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "Saldo tidak cukup. Saldo sekarang " + Rupiah.format(before) + ".");
            }
            if (draft.enforceLimits() && account.maxBalance() != null && next > account.maxBalance() && next > before) {
                throw new BusinessException(
                        "balance_limit_exceeded",
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "Saldo penerima akan melebihi batas " + Rupiah.format(account.maxBalance()) + ".");
            }
            balances.put(account.id(), next);
            after[i] = next;
        }

        UUID journalId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO journals (id, kind, description, external_ref, created_by, occurred_at)
                        VALUES (:id, :kind, :description, :ref, :by, :at)""")
                .param("id", journalId)
                .param("kind", draft.kind().name())
                .param("description", draft.description())
                .param("ref", draft.externalRef())
                .param("by", draft.createdBy())
                .param("at", Timestamp.from(draft.occurredAt()))
                .update();
        for (int i = 0; i < draft.lines().size(); i++) {
            var line = draft.lines().get(i);
            jdbc.sql("""
                            INSERT INTO entries (journal_id, account_id, side, amount, balance_after)
                            VALUES (:journal, :account, :side, :amount, :after)""")
                    .param("journal", journalId)
                    .param("account", line.accountId())
                    .param("side", line.side().name())
                    .param("amount", line.amount())
                    .param("after", after[i])
                    .update();
        }
        balances.forEach(accounts::updateBalance);
        return journalId;
    }
}
