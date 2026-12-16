package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.money.Money;
import com.neobank.neobank.shared.persistence.BaseEntity;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "loans")
public class Loan extends BaseEntity {

    private static final BigDecimal MONTHS_PER_YEAR = BigDecimal.valueOf(12);

    @Column(nullable = false, unique = true, updatable = false, length = 32)
    private String loanReference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST, optional = false)
    @JoinColumn(name = "ledger_account_id", nullable = false, updatable = false, unique = true)
    private LedgerAccount ledgerAccount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "disbursement_account_id", nullable = false, updatable = false)
    private Account disbursementAccount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repayment_account_id", nullable = false)
    private Account repaymentAccount;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal principal;

    @Column(nullable = false, updatable = false, precision = 6, scale = 4)
    private BigDecimal annualInterestRate;

    @Column(nullable = false, updatable = false)
    private int termMonths;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "disbursement_transaction_id", unique = true)
    private BankTransaction disbursementTransaction;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payoff_transaction_id", unique = true)
    private BankTransaction payoffTransaction;

    @OneToMany(mappedBy = "loan", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("installmentNumber")
    private List<LoanInstallment> installments = new ArrayList<>();

    public static Loan createNew(
            String loanReference,
            String ledgerReference,
            Customer customer,
            Account disbursementAccount,
            Account repaymentAccount,
            BigDecimal principal,
            BigDecimal annualInterestRate,
            int termMonths,
            LocalDate disbursedOn
    ) {
        if(loanReference == null || !loanReference.matches("[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Loan reference must be exactly 32 hexadecimal characters");
        }

        if(customer == null) {
            throw new IllegalArgumentException("Customer cannot be null");
        }

        if(disbursementAccount == null || repaymentAccount == null) {
            throw new IllegalArgumentException("Disbursement and repayment accounts cannot be null");
        }

        if(disbursementAccount.getCurrency() != repaymentAccount.getCurrency()) {
            throw new IllegalArgumentException("Disbursement and repayment accounts must use the same currency");
        }

        if(principal == null || principal.signum() <= 0) {
            throw new IllegalArgumentException("Principal must be greater than zero");
        }

        if(Money.hasFractionalCents(principal)) {
            throw new IllegalArgumentException("Principal must not have more than 2 decimal places");
        }

        if(annualInterestRate == null
                || annualInterestRate.signum() <= 0
                || annualInterestRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Annual interest rate must be greater than 0 and less than 1");
        }

        if(annualInterestRate.stripTrailingZeros().scale() > 4) {
            throw new IllegalArgumentException("Annual interest rate must not have more than 4 decimal places");
        }

        if(termMonths <= 0) {
            throw new IllegalArgumentException("Term must be at least one month");
        }

        if(disbursedOn == null) {
            throw new IllegalArgumentException("Disbursement date cannot be null");
        }

        CurrencyCode currency = disbursementAccount.getCurrency();

        Loan loan = new Loan();
        loan.loanReference = loanReference;
        loan.customer = customer;
        loan.ledgerAccount = LedgerAccount.createNew(ledgerReference, LedgerAccountType.ASSET, currency, BigDecimal.ZERO, null);
        loan.disbursementAccount = disbursementAccount;
        loan.repaymentAccount = repaymentAccount;
        loan.principal = principal.setScale(2, RoundingMode.UNNECESSARY);
        loan.annualInterestRate = annualInterestRate.setScale(4, RoundingMode.UNNECESSARY);
        loan.termMonths = termMonths;
        loan.buildRepaymentSchedule(disbursedOn);

        return loan;
    }

    public void recordDisbursement(BankTransaction disbursementTransaction) {
        if(disbursementTransaction == null) {
            throw new IllegalArgumentException("Disbursement transaction cannot be null");
        }

        if(disbursementTransaction.getTransactionType() != TransactionType.LOAN_DISBURSEMENT) {
            throw new IllegalArgumentException("Disbursement transaction must be of type LOAN_DISBURSEMENT");
        }

        if(this.disbursementTransaction != null) {
            throw new IllegalStateException("Loan is already disbursed");
        }

        this.disbursementTransaction = disbursementTransaction;
    }

    public void recordPayoff(BankTransaction payoffTransaction) {
        if(payoffTransaction == null || payoffTransaction.getTransactionType() != TransactionType.LOAN_PAYOFF) {
            throw new IllegalArgumentException("Payoff transaction must be of type LOAN_PAYOFF");
        }

        if(this.payoffTransaction != null) {
            throw new IllegalStateException("Loan is already paid off");
        }

        this.payoffTransaction = payoffTransaction;
    }

    public void changeRepaymentAccount(Account newRepaymentAccount) {
        ensureActive();
        ensureCanBeRepaidFrom(newRepaymentAccount);

        this.repaymentAccount = newRepaymentAccount;
    }

    public void ensureActive() {
        if(getStatus() == LoanStatus.PAID_OFF) {
            throw new LoanPaidOffException("The loan is already paid off");
        }
    }

    public void ensureCanBeRepaidFrom(Account account) {
        if(account == null) {
            throw new IllegalArgumentException("Repayment account cannot be null");
        }

        if(account.getAccountType() != AccountType.CURRENT) {
            throw new InvalidRepaymentAccountException("Loans can only be repaid from a current account");
        }

        if(account.getCurrency() != getCurrency()) {
            throw new InvalidRepaymentAccountException("The repayment account must use the loan currency " + getCurrency());
        }

        account.getLedgerAccount().ensureCanDebit();
    }

    public List<LoanInstallment> getInstallments() {
        return Collections.unmodifiableList(installments);
    }

    public CurrencyCode getCurrency() {
        return ledgerAccount.getCurrency();
    }

    public LoanStatus getStatus() {
        return ledgerAccount.getStatus() == LedgerAccountStatus.CLOSED ? LoanStatus.PAID_OFF : LoanStatus.ACTIVE;
    }

    public BigDecimal getOutstandingPrincipal() {
        return ledgerAccount.getBalance();
    }

    public BigDecimal getInstallmentAmount() {
        return installments.getFirst().getAmount();
    }

    public Optional<LoanInstallment> getNextUnpaidInstallment() {
        return installments.stream()
                .filter(installment -> !installment.isPaid())
                .findFirst();
    }

    public List<LoanInstallment> getUnpaidInstallmentsDueBy(LocalDate date) {
        return installments.stream()
                .filter(installment -> {
                    LoanInstallmentStatus status = installment.getStatus(date);
                    return status == LoanInstallmentStatus.DUE || status == LoanInstallmentStatus.OVERDUE;
                })
                .toList();
    }

    public Optional<LoanInstallment> getCurrentInstallmentIfUnpaid(LocalDate today) {
        return installments.stream()
                .filter(installment -> installment.getDueDate().isAfter(today))
                .findFirst()
                .filter(installment -> !installment.isPaid());
    }

    // Today once the last due date has passed.
    public LocalDate getNextScheduledDueDate(LocalDate today) {
        return installments.stream()
                .map(LoanInstallment::getDueDate)
                .filter(dueDate -> !dueDate.isBefore(today))
                .findFirst()
                .orElse(today);
    }

    // The payoff charges these installments' interest without a repayment of their own.
    public List<LoanInstallment> getInstallmentsSettledByPayoff() {
        return installments.stream()
                .filter(installment -> installment.getRepaymentTransaction() == null && installment.getInterestTransaction() != null)
                .toList();
    }

    public boolean hasOverdueInstallment(LocalDate today) {
        return installments.stream()
                .anyMatch(installment -> installment.getStatus(today) == LoanInstallmentStatus.OVERDUE);
    }

    // Standard amortization: equal installments, and the last one takes the rounding remainder.
    static List<ScheduledInstallment> amortize(BigDecimal principal, BigDecimal annualInterestRate, int termMonths) {
        BigDecimal monthlyRate = annualInterestRate.divide(MONTHS_PER_YEAR, MathContext.DECIMAL128);
        BigDecimal growth = BigDecimal.ONE.add(monthlyRate).pow(termMonths, MathContext.DECIMAL128);
        BigDecimal installmentAmount = principal
                .multiply(monthlyRate)
                .multiply(growth)
                .divide(growth.subtract(BigDecimal.ONE), 2, RoundingMode.HALF_UP);

        List<ScheduledInstallment> schedule = new ArrayList<>();
        BigDecimal remainingPrincipal = principal;

        for(int number = 1; number <= termMonths; number++) {
            BigDecimal interest = remainingPrincipal.multiply(monthlyRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal principalPart = number == termMonths
                    ? remainingPrincipal
                    : installmentAmount.subtract(interest).min(remainingPrincipal);

            if(principalPart.signum() <= 0) {
                throw new IllegalArgumentException("Principal is too small for the term");
            }

            schedule.add(new ScheduledInstallment(principalPart, interest));

            remainingPrincipal = remainingPrincipal.subtract(principalPart);
        }

        return schedule;
    }

    private void buildRepaymentSchedule(LocalDate disbursedOn) {
        LocalDate firstPeriodStart = disbursedOn.withDayOfMonth(Math.min(disbursedOn.getDayOfMonth(), 28));
        List<ScheduledInstallment> schedule = amortize(principal, annualInterestRate, termMonths);

        for(int number = 1; number <= schedule.size(); number++) {
            ScheduledInstallment scheduled = schedule.get(number - 1);

            installments.add(new LoanInstallment(
                    this,
                    number,
                    firstPeriodStart.plusMonths(number),
                    scheduled.principalAmount(),
                    scheduled.interestAmount()
            ));
        }
    }

    record ScheduledInstallment(BigDecimal principalAmount, BigDecimal interestAmount) {

        BigDecimal amount() {
            return principalAmount.add(interestAmount);
        }
    }
}
