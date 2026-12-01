package com.neobank.neobank.loan;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface LoanInstallmentRepository extends JpaRepository<LoanInstallment, Long> {

    Page<LoanInstallment> findByLoan_LoanReferenceOrderByInstallmentNumber(String loanReference, Pageable pageable);

    // The repayment, late fee and penalty interest transactions an installment was paid with.
    @EntityGraph(attributePaths = "loan")
    @Query("""
            select installment from LoanInstallment installment
            where installment.repaymentTransaction.id in :transactionIds
               or installment.lateFeeTransaction.id in :transactionIds
               or installment.penaltyInterestTransaction.id in :transactionIds
            """)
    List<LoanInstallment> findAllByPaymentTransactionIdIn(@Param("transactionIds") Collection<Long> transactionIds);
}
