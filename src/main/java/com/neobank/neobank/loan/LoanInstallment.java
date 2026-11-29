package com.neobank.neobank.loan;

import com.neobank.neobank.shared.persistence.BaseEntity;
import com.neobank.neobank.transaction.BankTransaction;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "loan_installments")
public class LoanInstallment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "loan_id", nullable = false, updatable = false)
    private Loan loan;

    @Column(nullable = false, updatable = false)
    private int installmentNumber;

    @Column(nullable = false, updatable = false)
    private LocalDate dueDate;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal principalAmount;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal interestAmount;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "repayment_transaction_id", unique = true)
    private BankTransaction repaymentTransaction;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interest_transaction_id", unique = true)
    private BankTransaction interestTransaction;

    LoanInstallment(
            Loan loan,
            int installmentNumber,
            LocalDate dueDate,
            BigDecimal principalAmount,
            BigDecimal interestAmount
    ) {
        this.loan = loan;
        this.installmentNumber = installmentNumber;
        this.dueDate = dueDate;
        this.principalAmount = principalAmount;
        this.interestAmount = interestAmount;
    }

    public BigDecimal getAmount() {
        return principalAmount.add(interestAmount);
    }

    public LoanInstallmentStatus getStatus(LocalDate today) {
        if(today == null) {
            throw new IllegalArgumentException("Today must not be null");
        }

        if(repaymentTransaction != null) {
            return LoanInstallmentStatus.PAID;
        }

        if(dueDate.isEqual(today)) {
            return LoanInstallmentStatus.DUE;
        }

        return dueDate.isBefore(today) ? LoanInstallmentStatus.OVERDUE : LoanInstallmentStatus.SCHEDULED;
    }
}
