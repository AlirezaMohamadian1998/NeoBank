package com.neobank.neobank.loan;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface LoanRepository extends JpaRepository<Loan, Long> {

    @EntityGraph(attributePaths = {"ledgerAccount", "disbursementAccount", "repaymentAccount", "installments"})
    Optional<Loan> findByLoanReferenceAndCustomer_EmailIgnoreCase(String loanReference, String email);

    boolean existsByLoanReferenceAndCustomer_EmailIgnoreCase(String loanReference, String email);

    @EntityGraph(attributePaths = "ledgerAccount")
    Page<Loan> findAllByCustomer_EmailIgnoreCaseOrderByCreatedAtDescIdDesc(String email, Pageable pageable);

    long countByCustomerAndLedgerAccount_Status(Customer customer, LedgerAccountStatus status);

    @Query("""
            select count(installment) > 0 from LoanInstallment installment
            where installment.loan.customer = :customer
              and installment.repaymentTransaction is null
              and installment.dueDate < :today
            """)
    boolean hasOverdueInstallment(@Param("customer") Customer customer, @Param("today") LocalDate today);
}
