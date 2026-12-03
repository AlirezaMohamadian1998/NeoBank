package com.neobank.neobank.account;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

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
}
