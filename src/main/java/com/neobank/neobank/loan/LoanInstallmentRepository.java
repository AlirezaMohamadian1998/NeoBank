package com.neobank.neobank.loan;

import com.neobank.neobank.transaction.BankTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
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

    Optional<LoanInstallment> findByLoan_LoanReferenceAndDueDate(String loanReference, LocalDate dueDate);

    @Query("""
            select installment from LoanInstallment installment
            join fetch installment.loan loan
            where installment.repaymentTransaction is null
              and installment.dueDate >= :from
              and installment.dueDate <= :to
              and loan.ledgerAccount.status <> com.neobank.neobank.ledger.LedgerAccountStatus.CLOSED
            """)
    List<LoanInstallment> findUnpaidDueBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
