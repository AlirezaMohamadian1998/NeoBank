package com.neobank.neobank.ledger;

import com.neobank.neobank.reconciliation.BalanceMismatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, Long> {
    Optional<LedgerAccount> findByLedgerReference(String ledgerReference);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<LedgerAccount> findForShareById(Long id);

    // An entry counts once it is applied: a customer entry at posting (balance_after set), an internal one once projected.
    // Comparing within one statement keeps a projection running meanwhile from showing up as a mismatch.
    @Query(value = """
            SELECT a.ledger_reference AS ledgerReference,
                   a.balance AS storedBalance,
                   CASE WHEN a.type IN ('LIABILITY', 'INCOME') THEN 1 ELSE -1 END
                       * COALESCE(SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount ELSE -e.amount END), 0) AS appliedEntriesTotal
            FROM ledger_accounts a
            LEFT JOIN (ledger_entries e LEFT JOIN projected_internal_entries p ON p.ledger_entry_id = e.id)
                ON e.ledger_account_id = a.id AND (e.balance_after IS NOT NULL OR p.ledger_entry_id IS NOT NULL)
            GROUP BY a.id, a.ledger_reference, a.balance, a.type
            HAVING a.balance <> CASE WHEN a.type IN ('LIABILITY', 'INCOME') THEN 1 ELSE -1 END
                       * COALESCE(SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
            ORDER BY a.ledger_reference
            """, nativeQuery = true)
    List<BalanceMismatch> findBalanceMismatches();

    // For operations on one account: parallel ones wait here for its balance instead of losing the version check and retrying.
    // Call it before anything else loads the account, or the balance read earlier is kept.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from LedgerAccount l
            where l.id = (
                select a.ledgerAccount.id from Account a
                where a.accountNumber = :accountNumber and a.customer.email = :email
            )
            """)
    Optional<LedgerAccount> findAndLockByAccountNumberAndCustomerEmail(
            @Param("accountNumber") String accountNumber,
            @Param("email") String email
    );
}
