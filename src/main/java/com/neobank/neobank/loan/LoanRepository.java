package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.transaction.BankTransaction;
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
import java.util.List;
import java.util.Optional;

@Repository
public interface LoanRepository extends JpaRepository<Loan, Long> {

    @EntityGraph(attributePaths = {"ledgerAccount", "disbursementAccount", "repaymentAccount", "installments"})
    Optional<Loan> findByLoanReferenceAndCustomer_Email(String loanReference, String email);

    boolean existsByLoanReferenceAndCustomer_Email(String loanReference, String email);

    // No entity graph: PostgreSQL would lock the joined rows as well.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Loan> findAndLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Loan> findAndLockByLoanReferenceAndCustomer_Email(String loanReference, String email);

    @Query("""
            select distinct installment.loan.id from LoanInstallment installment
            where installment.repaymentTransaction is null
              and installment.dueDate <= :today
              and installment.loan.ledgerAccount.status = com.neobank.neobank.ledger.LedgerAccountStatus.ACTIVE
            """)
    List<Long> findIdsWithInstallmentDueBy(@Param("today") LocalDate today);

    @EntityGraph(attributePaths = "ledgerAccount")
    Page<Loan> findAllByCustomer_EmailOrderByCreatedAtDescIdDesc(String email, Pageable pageable);

    Optional<Loan> findByDisbursementTransaction(BankTransaction disbursementTransaction);

    @EntityGraph(attributePaths = "installments")
    Optional<Loan> findByPayoffTransaction(BankTransaction payoffTransaction);

    long countByCustomerAndLedgerAccount_Status(Customer customer, LedgerAccountStatus status);

    // No status filter: joining the loans' ledgers would lock them too.
    @Lock(LockModeType.PESSIMISTIC_READ)
    List<Loan> findAllForShareByRepaymentAccount(Account repaymentAccount);

    @Query("""
            select count(installment) > 0 from LoanInstallment installment
            where installment.loan.customer = :customer
              and installment.repaymentTransaction is null
              and installment.dueDate < :today
              and installment.loan.ledgerAccount.status = com.neobank.neobank.ledger.LedgerAccountStatus.ACTIVE
            """)
    boolean hasOverdueInstallment(@Param("customer") Customer customer, @Param("today") LocalDate today);
}
