package com.neobank.neobank.transaction;

import com.neobank.neobank.reconciliation.UnbalancedTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long>, JpaSpecificationExecutor<BankTransaction> {
    @EntityGraph(attributePaths = {"entries", "entries.ledgerAccount"})
    Optional<BankTransaction> findByReference(String reference);

    /**
     * Loads a transaction with {@code SELECT ... FOR UPDATE}, so concurrent callers queue on this row
     * until the holder commits and then read its committed state.
     * Nothing is fetched by join on purpose: PostgreSQL would otherwise lock the joined rows as well.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select t from BankTransaction t
            where t.reference = :reference
              and t.transactionType = :transactionType
            """)
    Optional<BankTransaction> findForUpdateByReferenceAndTransactionType(
            @Param("reference") String reference,
            @Param("transactionType") TransactionType transactionType
    );

    @Query(value = """
            SELECT t.reference AS reference,
                   e.currency AS currency,
                   SUM(CASE WHEN e.direction = 'DEBIT' THEN e.amount ELSE -e.amount END) AS difference
            FROM bank_transactions t
            JOIN ledger_entries e ON e.transaction_id = t.id
            GROUP BY t.id, t.reference, e.currency
            HAVING SUM(CASE WHEN e.direction = 'DEBIT' THEN e.amount ELSE -e.amount END) <> 0
            ORDER BY t.reference
            """, nativeQuery = true)
    List<UnbalancedTransaction> findUnbalanced();
}
