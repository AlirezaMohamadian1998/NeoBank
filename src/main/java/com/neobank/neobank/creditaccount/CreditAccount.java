package com.neobank.neobank.creditaccount;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.money.Money;
import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "credit_accounts")
public class CreditAccount extends BaseEntity {

    @Column(nullable = false, unique = true, updatable = false, length = 14)
    private String accountNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST, optional = false)
    @JoinColumn(name = "ledger_account_id", nullable = false, updatable = false, unique = true)
    private LedgerAccount ledgerAccount;

    @Column(nullable = false, updatable = false, precision = 6, scale = 4)
    private BigDecimal annualInterestRate;

    @Column(nullable = false)
    private LocalDate nextStatementDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payoff_account_id")
    private Account payoffAccount;

    private CreditAccount(
            String accountNumber,
            Customer customer,
            LedgerAccount ledgerAccount,
            BigDecimal annualInterestRate,
            LocalDate nextStatementDate
    ) {
        this.accountNumber = accountNumber;
        this.customer = customer;
        this.ledgerAccount = ledgerAccount;
        this.annualInterestRate = annualInterestRate;
        this.nextStatementDate = nextStatementDate;
    }

    public static CreditAccount createNew(
            String accountNumber,
            String ledgerReference,
            Customer customer,
            CurrencyCode currency,
            BigDecimal creditLimit,
            BigDecimal annualInterestRate,
            LocalDate openedOn
    ) {
        if(accountNumber == null || !accountNumber.matches("[0-9]{14}")) {
            throw new IllegalArgumentException("Account number must be exactly 14 numeric characters");
        }

        if(customer == null) {
            throw new IllegalArgumentException("Customer cannot be null");
        }

        if(creditLimit == null) {
            throw new IllegalArgumentException("Credit limit cannot be null");
        }

        if(creditLimit.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Credit limit must be greater than zero");
        }

        if(Money.hasFractionalCents(creditLimit)) {
            throw new IllegalArgumentException("Credit limit must not have more than 2 decimal places");
        }

        if(annualInterestRate == null) {
            throw new IllegalArgumentException("Annual interest rate cannot be null");
        }

        if(annualInterestRate.compareTo(BigDecimal.ZERO) < 0 || annualInterestRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Annual interest rate must be at least 0 and less than 1");
        }

        if(annualInterestRate.stripTrailingZeros().scale() > 4) {
            throw new IllegalArgumentException("Annual interest rate must not have more than 4 decimal places");
        }

        if(openedOn == null) {
            throw new IllegalArgumentException("Opening date cannot be null");
        }

        LedgerAccount ledgerAccount = LedgerAccount.createNew(
                ledgerReference,
                LedgerAccountType.ASSET,
                currency,
                null,
                creditLimit
        );

        return new CreditAccount(
                accountNumber,
                customer,
                ledgerAccount,
                annualInterestRate.setScale(4, RoundingMode.UNNECESSARY),
                openedOn.withDayOfMonth(Math.min(openedOn.getDayOfMonth(), 28)).plusMonths(1)
        );
    }

    public void advanceStatementDate() {
        nextStatementDate = nextStatementDate.plusMonths(1);
    }

    public void close(Account payoffAccount, Instant now) {
        if(payoffAccount == null) {
            throw new IllegalArgumentException("Payoff account cannot be null");
        }

        ensureOpen();
        ledgerAccount.close(now);
        this.payoffAccount = payoffAccount;
    }

    public void changeCreditLimit(BigDecimal newCreditLimit) {
        ensureOpen();
        ledgerAccount.changeMaxBalance(newCreditLimit);
    }

    public void lowerCreditLimit(BigDecimal newCreditLimit) {
        ensureOpen();

        if(newCreditLimit.compareTo(getCreditLimit()) >= 0) {
            throw new InvalidCreditLimitReductionException(
                    "The credit limit must be below the current limit of " + getCreditLimit().toPlainString()
            );
        }

        BigDecimal usedCredit = ledgerAccount.getBalance().add(ledgerAccount.getHeldAmount());

        if(newCreditLimit.compareTo(usedCredit) < 0) {
            throw new CreditLimitBelowUsedCreditException(
                    "The credit limit can't be below the " + usedCredit.toPlainString() + " owed and on hold"
            );
        }

        ledgerAccount.changeMaxBalance(newCreditLimit);
    }

    public boolean isClosed() {
        return ledgerAccount.getStatus() == LedgerAccountStatus.CLOSED;
    }

    @Transient
    public Instant getClosedAt() {
        return ledgerAccount.getClosedAt();
    }

    public void ensureOpen() {
        if(isClosed()) {
            throw new CreditAccountClosedException("Credit account is closed");
        }
    }

    public void ensureNothingOnHold() {
        if(ledgerAccount.getHeldAmount().signum() != 0) {
            throw new CreditAccountHasHoldsException("Credit cards can't be closed while card payments are on hold");
        }
    }

    public CurrencyCode getCurrency() {
        return ledgerAccount.getCurrency();
    }

    public BigDecimal getCreditLimit() {
        return ledgerAccount.getMaxBalance();
    }

    public BigDecimal getAvailableCredit() {
        return ledgerAccount.getAvailableToSpend().orElseThrow();
    }

    public void ensureWithinOutstandingBalance(BigDecimal amount) {
        if(amount == null) {
            throw new IllegalArgumentException("Amount must not be null");
        }

        BigDecimal outstandingBalance = ledgerAccount.getBalance().max(BigDecimal.ZERO).setScale(2, RoundingMode.UNNECESSARY);

        if(amount.compareTo(outstandingBalance) > 0) {
            throw new RepaymentExceedsBalanceException(
                    "Repayment exceeds the outstanding balance of " + outstandingBalance.toPlainString()
            );
        }
    }}
