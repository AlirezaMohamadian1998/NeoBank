package com.neobank.neobank.application;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.shared.money.Money;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;

@Entity
@Getter
@Table(name = "loan_applications")
@DiscriminatorValue("LOAN")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanApplication extends Application {

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal principal;

    @Column(nullable = false, updatable = false)
    private int termMonths;

    // The rate when applying, which the Loan gets on Approval
    @Column(nullable = false, updatable = false, precision = 6, scale = 4)
    private BigDecimal annualInterestRate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "disbursement_account_id", nullable = false, updatable = false)
    private Account disbursementAccount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repayment_account_id", nullable = false, updatable = false)
    private Account repaymentAccount;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "loan_id", unique = true)
    private Loan loan;

    private LoanApplication(
            String applicationReference,
            Customer customer,
            Account disbursementAccount,
            Account repaymentAccount,
            BigDecimal principal,
            int termMonths,
            BigDecimal annualInterestRate,
            Instant submittedAt,
            Duration validity
    ) {
        super(applicationReference, customer, submittedAt, validity);
        this.disbursementAccount = disbursementAccount;
        this.repaymentAccount = repaymentAccount;
        this.principal = principal;
        this.termMonths = termMonths;
        this.annualInterestRate = annualInterestRate;
    }

    public static LoanApplication createNew(
            String applicationReference,
            Customer customer,
            Account disbursementAccount,
            Account repaymentAccount,
            BigDecimal principal,
            int termMonths,
            BigDecimal annualInterestRate,
            Instant submittedAt,
            Duration validity
    ) {
        if(disbursementAccount == null || repaymentAccount == null) {
            throw new IllegalArgumentException("Disbursement and repayment accounts cannot be null");
        }

        if(principal == null || principal.signum() <= 0) {
            throw new IllegalArgumentException("Principal must be greater than zero");
        }

        if(Money.hasFractionalCents(principal)) {
            throw new IllegalArgumentException("Principal must not have more than 2 decimal places");
        }

        if(termMonths <= 0) {
            throw new IllegalArgumentException("Term must be at least one month");
        }

        if(annualInterestRate == null
                || annualInterestRate.signum() <= 0
                || annualInterestRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Annual interest rate must be greater than 0 and less than 1");
        }

        return new LoanApplication(
                applicationReference,
                customer,
                disbursementAccount,
                repaymentAccount,
                principal.setScale(2, RoundingMode.UNNECESSARY),
                termMonths,
                annualInterestRate.setScale(4, RoundingMode.UNNECESSARY),
                submittedAt,
                validity
        );
    }

    @Override
    public ApplicationKind getKind() {
        return ApplicationKind.LOAN;
    }

    public void approve(Admin admin, Loan loan, Instant now) {
        if(loan == null) {
            throw new IllegalArgumentException("Loan cannot be null");
        }

        markApproved(admin, now);
        this.loan = loan;
    }
}
