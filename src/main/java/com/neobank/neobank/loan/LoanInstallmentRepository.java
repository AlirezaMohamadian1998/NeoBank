package com.neobank.neobank.loan;

import com.neobank.neobank.transaction.BankTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface LoanInstallmentRepository extends JpaRepository<LoanInstallment, Long> {

    @EntityGraph(attributePaths = "repaymentTransaction")
    Page<LoanInstallment> findByLoan_LoanReferenceOrderByInstallmentNumber(String loanReference, Pageable pageable);

    @EntityGraph(attributePaths = "loan")
    Optional<LoanInstallment> findByRepaymentTransaction(BankTransaction repaymentTransaction);

    List<LoanInstallment> findAllByRepaymentTransaction_IdIn(Collection<Long> repaymentTransactionIds);
}
