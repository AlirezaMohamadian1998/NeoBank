package com.neobank.neobank.account;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Entity
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
@AllArgsConstructor(access = lombok.AccessLevel.PRIVATE)
@Table(name = "accounts")
public class Account extends BaseEntity {

    @Column(nullable = false, unique = true, updatable = false, length = 14)
    private String accountNumber;

    @Column(length = 80)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AccountType accountType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, updatable = false)
    private Customer customer;

    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST, optional = false)
    @JoinColumn(name = "ledger_account_id", nullable = false, updatable = false, unique = true)
    private LedgerAccount ledgerAccount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payout_account_id")
    private Account payoutAccount;

    public static Account createNew(
            String accountNumber,
            String ledgerReference,
            String name,
            AccountType type,
            Customer customer,
            CurrencyCode currency
    ) {
        if (accountNumber == null || !accountNumber.matches("[0-9]{14}")) {
            throw new IllegalArgumentException(
                    "Account number must be exactly 14 numeric characters"
            );
        }

        if (type == null) {
            throw new IllegalArgumentException("Account type cannot be null");
        }

        if (customer == null) {
            throw new IllegalArgumentException("Customer cannot be null");
        }

        String normalizedName = null;

        if (name != null) {
            normalizedName = name.trim();

            if (normalizedName.isBlank()) {
                normalizedName = null;
            } else if (normalizedName.length() > 80) {
                throw new IllegalArgumentException(
                        "Account name cannot exceed 80 characters"
                );
            }
        }

        LedgerAccount ledgerAccount = LedgerAccount.createNew(
                ledgerReference,
                LedgerAccountType.LIABILITY,
                currency,
                BigDecimal.ZERO,
                null
        );

        return new Account(
                accountNumber,
                normalizedName,
                type,
                customer,
                ledgerAccount,
                null
        );
    }

    // closing has its own endpoint, because it pays the money out first
    public void changeStatus(LedgerAccountStatus targetStatus) {
        if (targetStatus == null) {
            throw new IllegalArgumentException("Target status cannot be null");
        }

        switch (targetStatus) {
            case ACTIVE -> ledgerAccount.unfreeze();
            case FROZEN -> ledgerAccount.freeze();
            case CLOSED -> throw new UnsupportedAccountStatusException("Accounts are closed through the close endpoint");
        }
    }

    // the Payout Account also takes whatever is owed to this account after it closes
    public void close(Account payoutAccount) {
        if (payoutAccount == null) {
            throw new IllegalArgumentException("Payout account cannot be null");
        }

        if (payoutAccount == this) {
            throw new IllegalArgumentException("An account cannot be its own payout account");
        }

        if (!payoutAccount.getCustomer().getId().equals(customer.getId())) {
            throw new IllegalArgumentException("The payout account must belong to the same customer");
        }

        payoutAccount.getLedgerAccount().ensureNotClosed();
        ledgerAccount.close();
        this.payoutAccount = payoutAccount;
    }

    @Transient
    public LedgerAccountStatus getStatus() {
        return ledgerAccount.getStatus();
    }

    @Transient
    public BigDecimal getBalance() {
        return ledgerAccount.getBalance();
    }

    @Transient
    public BigDecimal getAvailableBalance() {
        return ledgerAccount.getAvailableToSpend().orElseThrow();
    }

    @Transient
    public CurrencyCode getCurrency() {
        return ledgerAccount.getCurrency();
    }
}
