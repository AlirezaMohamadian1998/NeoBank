package com.neobank.neobank.account;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    @Query("select a.ledgerAccount.id from Account a where a.customer.email = :email")
    List<Long> findLedgerAccountIdsByCustomerEmail(@Param("email") String email);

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
}
