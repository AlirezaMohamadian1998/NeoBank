package com.neobank.neobank.creditaccount;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface CreditAccountRepository extends JpaRepository<CreditAccount, Long> {
    boolean existsByAccountNumber(String accountNumber);

    boolean existsByAccountNumberAndCustomer_Email(String accountNumber, String email);

    @EntityGraph(attributePaths = "ledgerAccount")
    Optional<CreditAccount> findByAccountNumberAndCustomer_Email(String accountNumber, String email);

    @EntityGraph(attributePaths = "ledgerAccount")
    Page<CreditAccount> findAllByCustomer_EmailOrderByCreatedAtDescIdDesc(String email, Pageable pageable);

    // No entity graph: PostgreSQL would lock the joined rows as well.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CreditAccount> findAndLockByAccountNumberAndCustomer_Email(String accountNumber, String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CreditAccount> findAndLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from CreditAccount c
            where c.customer.email = :customerEmail
              and c.id = (select card.creditAccount.id from CreditCard card where card.cardReference = :cardReference)
            """)
    Optional<CreditAccount> findAndLockByCardReferenceAndCustomerEmail(
            @Param("cardReference") String cardReference,
            @Param("customerEmail") String customerEmail
    );

    Optional<CreditAccount> findByLedgerAccount(LedgerAccount ledgerAccount);

    List<CreditAccount> findAllByCustomer_Email(String email);

    List<CreditAccount> findAllByLedgerAccount_IdInAndCustomer_Email(Collection<Long> ledgerAccountIds, String email);

    @EntityGraph(attributePaths = "ledgerAccount")
    List<CreditAccount> findAllByCustomerOrderByCreatedAtDescIdDesc(Customer customer);

    @Query("""
            select c.id from CreditAccount c
            where c.ledgerAccount.status = com.neobank.neobank.ledger.LedgerAccountStatus.ACTIVE
              and (c.nextStatementDate <= :today
                   or exists (
                       select s.id from CreditStatement s
                       where s.creditAccount = c
                         and s.statementDate = (select max(latest.statementDate) from CreditStatement latest where latest.creditAccount = c)
                         and s.dueDate < :today
                         and s.minimumPayment > 0
                         and s.lateFeeTransaction is null
                   ))
            """)
    List<Long> findIdsWithStatementOrLateFeeDue(@Param("today") LocalDate today);
}
