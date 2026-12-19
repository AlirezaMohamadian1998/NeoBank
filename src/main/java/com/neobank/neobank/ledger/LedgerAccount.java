package com.neobank.neobank.ledger;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.money.Money;
import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

@Entity
@Getter
@Table(name = "ledger_accounts")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LedgerAccount extends BaseEntity {

    @Version
    private Long version;

    @Column(nullable = false, unique = true, updatable = false, length = 32)
    private String ledgerReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private LedgerAccountType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private CurrencyCode currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(precision = 19, scale = 2, updatable = false)
    private BigDecimal minBalance;

    @Column(precision = 19, scale = 2)
    private BigDecimal maxBalance;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal heldAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LedgerAccountStatus status;

    @Column
    private Instant closedAt;

    public static LedgerAccount createNew(
            String ledgerReference,
            LedgerAccountType type,
            CurrencyCode currency,
            BigDecimal minBalance,
            BigDecimal maxBalance
    ) {
        if(ledgerReference == null) {
            throw new IllegalArgumentException("Ledger reference cannot be null");
        }

        if (!ledgerReference.matches("[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Ledger reference must be exactly 32 hexadecimal characters");
        }

        if (type == null) {
            throw new IllegalArgumentException("Ledger account type cannot be null");
        }

        if (currency == null) {
            throw new IllegalArgumentException("Currency cannot be null");
        }

        if (minBalance != null && minBalance.signum() > 0) {
            throw new IllegalArgumentException("Minimum balance must not be greater than zero");
        }

        if (maxBalance != null && maxBalance.signum() <= 0) {
            throw new IllegalArgumentException("Maximum balance must be greater than zero");
        }

        if (maxBalance != null && Money.hasFractionalCents(maxBalance)) {
            throw new IllegalArgumentException("Maximum balance must not have more than 2 decimal places");
        }

        return new LedgerAccount(
                null,
                ledgerReference,
                type,
                currency,
                BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY),
                minBalance == null ? null : minBalance.setScale(2, RoundingMode.UNNECESSARY),
                maxBalance == null ? null : maxBalance.setScale(2, RoundingMode.UNNECESSARY),
                BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY),
                LedgerAccountStatus.ACTIVE,
                null
        );
    }

    // a frozen account still takes money in
    public BigDecimal credit(BigDecimal amount) {
        ensureNotClosed();
        amount = validateAndNormalizeAmount(amount);

        return switch (type) {
            case LIABILITY, INCOME -> increase(amount);
            case ASSET, EXPENSE -> decrease(amount, BigDecimal.ZERO);
        };
    }

    public BigDecimal debit(BigDecimal amount) {
        ensureCanDebit();

        return applyDebit(validateAndNormalizeAmount(amount));
    }

    public Optional<BigDecimal> getAvailableToSpend() {
        return switch (type) {
            case LIABILITY, INCOME -> Optional.ofNullable(minBalance).map(min -> balance.subtract(heldAmount).subtract(min));
            case ASSET, EXPENSE -> Optional.ofNullable(maxBalance).map(max -> max.subtract(balance).subtract(heldAmount));
        };
    }

    public void ensureCanSpend(BigDecimal amount) {
        BigDecimal normalizedAmount = validateAndNormalizeAmount(amount);
        Optional<BigDecimal> available = getAvailableToSpend();

        if (available.isEmpty() || normalizedAmount.compareTo(available.get()) <= 0) {
            return;
        }

        throw switch (type) {
            case LIABILITY, INCOME -> new InsufficientFundsException();
            case ASSET, EXPENSE -> new CreditLimitExceededException(
                    "Amount exceeds the available credit of " + available.get().toPlainString()
            );
        };
    }

    // lets callers reject a debit before doing any work for it
    public void ensureCanDebit() {
        ensureNotClosed();
        ensureNotFrozen();
    }

    public void hold(BigDecimal amount) {
        ensureCanDebit();
        ensureCanSpend(amount);

        heldAmount = heldAmount.add(amount.setScale(2, RoundingMode.UNNECESSARY));
    }

    public void releaseHold(BigDecimal amount) {
        amount = validateAndNormalizeAmount(amount);

        if (amount.compareTo(heldAmount) > 0) {
            throw new IllegalStateException("Released amount exceeds the held amount");
        }

        heldAmount = heldAmount.subtract(amount);
    }

    // spends money a hold reserved, so the debit can never be larger than that hold;
    // the money was reserved before any freeze, so a freeze does not stop it
    public BigDecimal debitFromHold(BigDecimal heldAmount, BigDecimal debitAmount) {
        ensureNotClosed();
        heldAmount = validateAndNormalizeAmount(heldAmount);
        debitAmount = validateAndNormalizeAmount(debitAmount);

        if (debitAmount.compareTo(heldAmount) > 0) {
            throw new IllegalArgumentException("Debit amount exceeds the held amount");
        }

        releaseHold(heldAmount);
        return applyDebit(debitAmount);
    }

    public void freeze() {
        ensureNotClosed();

        if (status != LedgerAccountStatus.ACTIVE) {
            throw new InvalidAccountStatusTransitionException("Only active accounts can be frozen");
        }

        status = LedgerAccountStatus.FROZEN;
    }

    public void unfreeze() {
        ensureNotClosed();

        if (status != LedgerAccountStatus.FROZEN) {
            throw new InvalidAccountStatusTransitionException("Only frozen accounts can be unfrozen");
        }

        status = LedgerAccountStatus.ACTIVE;
    }

    public void changeMaxBalance(BigDecimal newMaxBalance) {
        ensureNotClosed();

        if (maxBalance == null) {
            throw new IllegalStateException("Only a ledger account with a maximum balance can have it changed");
        }

        if (newMaxBalance == null || newMaxBalance.signum() <= 0) {
            throw new IllegalArgumentException("Maximum balance must be greater than zero");
        }

        if (Money.hasFractionalCents(newMaxBalance)) {
            throw new IllegalArgumentException("Maximum balance must not have more than 2 decimal places");
        }

        maxBalance = newMaxBalance.setScale(2, RoundingMode.UNNECESSARY);
    }

    public void close(Instant now) {
        if (now == null) {
            throw new IllegalArgumentException("Closing time cannot be null");
        }

        ensureNotClosed();
        ensureNotFrozen();

        if (balance.compareTo(BigDecimal.ZERO) != 0) {
            throw new IllegalStateException("Ledger account cannot be closed with a non-zero balance");
        }

        if (heldAmount.signum() != 0) {
            throw new IllegalStateException("Ledger account cannot be closed with active holds");
        }

        status = LedgerAccountStatus.CLOSED;
        closedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    private BigDecimal applyDebit(BigDecimal amount) {
        return switch (type) {
            case ASSET, EXPENSE -> increase(amount);
            case LIABILITY, INCOME -> decrease(amount, heldAmount);
        };
    }

    private BigDecimal increase(BigDecimal amount) {
        balance = balance.add(amount);
        return balance;
    }

    // held money is reserved for debits, so only a debit has to leave it untouched
    private BigDecimal decrease(BigDecimal amount, BigDecimal reserved) {
        if (minBalance != null && balance.subtract(reserved).subtract(amount).compareTo(minBalance) < 0) {
            throw new InsufficientFundsException();
        }

        balance = balance.subtract(amount);
        return balance;
    }

    public void ensureNotClosed() {
        if (status == LedgerAccountStatus.CLOSED) {
            throw new AccountClosedException("Account is closed");
        }
    }

    private void ensureNotFrozen() {
        if (status == LedgerAccountStatus.FROZEN) {
            throw new AccountFrozenException();
        }
    }

    private BigDecimal validateAndNormalizeAmount(BigDecimal amount) {
        if (amount == null) {
            throw new IllegalArgumentException("Amount must not be null");
        }

        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Amount must be greater than zero"
            );
        }

        if (Money.hasFractionalCents(amount)) {
            throw new IllegalArgumentException(
                    "Amount must not have more than 2 decimal places"
            );
        }

        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }
}
