package com.neobank.neobank.account;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {
    boolean existsByAccountNumber(String accountNumber);

    @EntityGraph(attributePaths = "ledgerAccount")
    List<Account> findAllByCustomer_EmailOrderByCreatedAtDesc(String email);

    @EntityGraph(attributePaths = "ledgerAccount")
    Optional<Account> findByAccountNumberAndCustomer_Email(String accountNumber, String email);

    @EntityGraph(attributePaths = "ledgerAccount")
    Optional<Account> findByAccountNumber(String accountNumber);

    @EntityGraph(attributePaths = "ledgerAccount")
    List<Account> findAllByCustomer_Email(String email);

    @EntityGraph(attributePaths = "customer")
    Optional<Account> findByLedgerAccount_Id(Long ledgerAccountId);

    List<Account> findAllByLedgerAccount_IdInAndCustomer_Email(Collection<Long> ledgerAccountIds, String email);

    @Query("""
            select a.ledgerAccount.id from Account a
            where a.accountNumber = :accountNumber and a.customer.email = :email
            """)
    Optional<Long> findLedgerAccountIdByAccountNumberAndCustomerEmail(
            @Param("accountNumber") String accountNumber,
            @Param("email") String email
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Account> findAndLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<Account> findForShareByAccountNumber(String accountNumber);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<Account> findForShareByAccountNumberAndCustomer_Email(String accountNumber, String email);

    @Query("select a.id from Account a where a.accountNumber = :accountNumber and a.customer.email = :email")
    Optional<Long> findIdByAccountNumberAndCustomerEmail(@Param("accountNumber") String accountNumber, @Param("email") String email);

    // Transfers between the customer's own Deposit Accounts are left out: the money never left them
    // Each row fills a MonthlyAccountTotals. Rules for its methods:
    // - Must start with get: without it, Spring doesn't fill the method
    // - The rest of the name must match a column alias: getMoneyIn() reads AS moneyIn
    // - Case is ignored, because PostgreSQL lowercases unquoted aliases (moneyIn comes back as moneyin)
    @Query(value = """
            SELECT account.id AS accountId,
                   TO_CHAR(entry.created_at AT TIME ZONE 'UTC', 'YYYY-MM') AS month,
                   COALESCE(SUM(entry.amount) FILTER (WHERE entry.direction = 'CREDIT'), 0.00) AS moneyIn,
                   COALESCE(SUM(entry.amount) FILTER (WHERE entry.direction = 'DEBIT'), 0.00) AS moneyOut
            FROM accounts account
            JOIN ledger_entries entry ON entry.ledger_account_id = account.ledger_account_id
            WHERE account.customer_id = :customerId
              AND entry.created_at >= :from
              AND NOT EXISTS (
                  SELECT 1 FROM ledger_entries other
                  JOIN accounts own ON own.ledger_account_id = other.ledger_account_id
                  WHERE other.transaction_id = entry.transaction_id
                    AND own.customer_id = account.customer_id
                    AND own.id <> account.id
              )
            GROUP BY account.id, month
            """, nativeQuery = true)
    List<MonthlyAccountTotals> findMonthlyTotals(@Param("customerId") Long customerId, @Param("from") Instant from);
}
