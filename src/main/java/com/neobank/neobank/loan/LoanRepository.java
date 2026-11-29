package com.neobank.neobank.loan;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface LoanRepository extends JpaRepository<Loan, Long> {

    @EntityGraph(attributePaths = {"ledgerAccount", "disbursementAccount", "repaymentAccount", "installments"})
    Optional<Loan> findByLoanReferenceAndCustomer_EmailIgnoreCase(String loanReference, String email);

    @EntityGraph(attributePaths = "ledgerAccount")
    Page<Loan> findAllByCustomer_EmailIgnoreCaseOrderByCreatedAtDescIdDesc(String email, Pageable pageable);
}
