package com.neobank.neobank.loan;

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
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface LoanRepository extends JpaRepository<Loan, Long> {

    @EntityGraph(attributePaths = {"ledgerAccount", "disbursementAccount", "repaymentAccount", "installments"})
    Optional<Loan> findByLoanReferenceAndCustomer_EmailIgnoreCase(String loanReference, String email);

    boolean existsByLoanReferenceAndCustomer_EmailIgnoreCase(String loanReference, String email);

    // No entity graph: MySQL would lock the joined rows as well.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Loan> findAndLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Loan> findAndLockByLoanReferenceAndCustomer_EmailIgnoreCase(String loanReference, String email);

    @Query("""
            select distinct installment.loan.id from LoanInstallment installment
            where installment.repaymentTransaction is null
              and installment.dueDate <= :today
              and installment.loan.ledgerAccount.status = com.neobank.neobank.ledger.LedgerAccountStatus.ACTIVE
            """)
    List<Long> findIdsWithInstallmentDueBy(@Param("today") LocalDate today);

    @EntityGraph(attributePaths = "ledgerAccount")
    Page<Loan> findAllByCustomer_EmailIgnoreCaseOrderByCreatedAtDescIdDesc(String email, Pageable pageable);

    Optional<Loan> findByDisbursementTransaction(BankTransaction disbursementTransaction);

    @EntityGraph(attributePaths = "installments")
    Optional<Loan> findByPayoffTransaction(BankTransaction payoffTransaction);

    List<Loan> findAllByDisbursementTransaction_IdIn(Collection<Long> disbursementTransactionIds);

    List<Loan> findAllByPayoffTransaction_IdIn(Collection<Long> payoffTransactionIds);

    long countByCustomerAndLedgerAccount_Status(Customer customer, LedgerAccountStatus status);

    @Query("""
            select count(installment) > 0 from LoanInstallment installment
            where installment.loan.customer = :customer
              and installment.repaymentTransaction is null
              and installment.dueDate < :today
              and installment.loan.ledgerAccount.status = com.neobank.neobank.ledger.LedgerAccountStatus.ACTIVE
            """)
    boolean hasOverdueInstallment(@Param("customer") Customer customer, @Param("today") LocalDate today);
}
