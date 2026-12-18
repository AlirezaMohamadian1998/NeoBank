package com.neobank.neobank.loan;

import com.neobank.neobank.shared.persistence.BaseEntity;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "loan_installments")
public class LoanInstallment extends BaseEntity {

    private static final BigDecimal DAYS_PER_YEAR = BigDecimal.valueOf(365);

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

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "late_fee_transaction_id", unique = true)
    private BankTransaction lateFeeTransaction;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "penalty_interest_transaction_id", unique = true)
    private BankTransaction penaltyInterestTransaction;

    // the day of its first Failed Collection, so the customer is emailed about it only once
    private LocalDate failedCollectionAt;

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

    public void recordFailedCollection(LocalDate today) {
        if (failedCollectionAt != null) {
            throw new IllegalStateException("Installment already had a failed collection");
        }

        failedCollectionAt = today;
    }

    public void recordPayment(
            BankTransaction interestTransaction,
            BankTransaction lateFeeTransaction,
            BankTransaction penaltyInterestTransaction,
            BankTransaction repaymentTransaction
    ) {
        if(repaymentTransaction == null || repaymentTransaction.getTransactionType() != TransactionType.LOAN_REPAYMENT) {
            throw new IllegalArgumentException("Repayment transaction must be of type LOAN_REPAYMENT");
        }

        recordInterestAndPenalties(interestTransaction, lateFeeTransaction, penaltyInterestTransaction);
        this.repaymentTransaction = repaymentTransaction;
    }

    // A payoff settles the installment through the loan ledger, so there is no repayment of its own.
    public void recordInterestAndPenalties(
            BankTransaction interestTransaction,
            BankTransaction lateFeeTransaction,
            BankTransaction penaltyInterestTransaction
    ) {
        if(isPaid()) {
            throw new IllegalStateException("Installment is already paid");
        }

        if((interestAmount.signum() > 0) != (interestTransaction != null)) {
            throw new IllegalArgumentException("An interest transaction is required exactly when the installment has interest");
        }

        if(interestTransaction != null && interestTransaction.getTransactionType() != TransactionType.LOAN_INTEREST) {
            throw new IllegalArgumentException("Interest transaction must be of type LOAN_INTEREST");
        }

        if(lateFeeTransaction != null && lateFeeTransaction.getTransactionType() != TransactionType.LOAN_LATE_FEE) {
            throw new IllegalArgumentException("Late fee transaction must be of type LOAN_LATE_FEE");
        }

        if(lateFeeTransaction != null && lateFeeTransaction.getRequestedAmount().compareTo(getAmount()) > 0) {
            throw new IllegalArgumentException("Late fee must not exceed the installment amount");
        }

        if(penaltyInterestTransaction != null
                && penaltyInterestTransaction.getTransactionType() != TransactionType.LOAN_PENALTY_INTEREST) {
            throw new IllegalArgumentException("Penalty interest transaction must be of type LOAN_PENALTY_INTEREST");
        }

        this.interestTransaction = interestTransaction;
        this.lateFeeTransaction = lateFeeTransaction;
        this.penaltyInterestTransaction = penaltyInterestTransaction;
    }

    public BigDecimal getAmount() {
        return principalAmount.add(interestAmount);
    }

    // A payoff settles the installments it doesn't collect one by one.
    public boolean isPaid() {
        return repaymentTransaction != null || loan.getStatus() == LoanStatus.PAID_OFF;
    }

    // Collected amount once charged; otherwise what is owed today (0 when paid in time).
    public BigDecimal getLateFee(LocalDate today, LoanProperties loanProperties) {
        if(lateFeeTransaction != null) {
            return lateFeeTransaction.getRequestedAmount();
        }

        if(isPaid() || !today.isAfter(dueDate.plusDays(loanProperties.lateFeeGraceDays()))) {
            return BigDecimal.ZERO.setScale(2);
        }

        return loanProperties.getLateFee(loan.getCurrency()).min(getAmount());
    }

    // Simple interest on the installment amount only, never on fees or on itself.
    public BigDecimal getPenaltyInterest(LocalDate today, LoanProperties loanProperties) {
        if(penaltyInterestTransaction != null) {
            return penaltyInterestTransaction.getRequestedAmount();
        }

        if(isPaid() || !today.isAfter(dueDate)) {
            return BigDecimal.ZERO.setScale(2);
        }

        return getAmount()
                .multiply(loan.getAnnualInterestRate().add(loanProperties.penaltyInterestMargin()))
                .multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(dueDate, today)))
                .divide(DAYS_PER_YEAR, 2, RoundingMode.HALF_UP);
    }

    public BigDecimal getAmountToCollect(LocalDate today, LoanProperties loanProperties) {
        return getAmount()
                .add(getLateFee(today, loanProperties))
                .add(getPenaltyInterest(today, loanProperties));
    }

    // Days from the due date to the day it was paid, or to today while unpaid; null while unpaid and not past due, 0 when paid on time
    public @Nullable Long getDaysLate(LocalDate today) {
        if(!isPaid() && !today.isAfter(dueDate)) {
            return null;
        }

        LocalDate paidOrToday = isPaid() ? getPaidOn() : today;
        return Math.max(0, ChronoUnit.DAYS.between(dueDate, paidOrToday));
    }

    // An Installment settled by a Payoff has no Repayment of its own, so the Payoff's date counts
    public @Nullable LocalDate getPaidOn() {
        if(!isPaid()) {
            return null;
        }

        BankTransaction payment = repaymentTransaction != null ? repaymentTransaction : loan.getPayoffTransaction();
        return LocalDate.ofInstant(payment.getCreatedAt(), ZoneOffset.UTC);
    }

    public LoanInstallmentStatus getStatus(LocalDate today) {
        if(today == null) {
            throw new IllegalArgumentException("Today must not be null");
        }

        if(isPaid()) {
            return LoanInstallmentStatus.PAID;
        }

        if(dueDate.isEqual(today)) {
            return LoanInstallmentStatus.DUE;
        }

        return dueDate.isBefore(today) ? LoanInstallmentStatus.OVERDUE : LoanInstallmentStatus.SCHEDULED;
    }
}
