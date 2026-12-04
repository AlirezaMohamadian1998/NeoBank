package com.neobank.neobank.savings;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.shared.persistence.BaseEntity;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "savings_interest_periods")
public class InterestPeriod extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false, updatable = false)
    private Account account;

    @Column(nullable = false, updatable = false)
    private LocalDate periodStart;

    // exclusive: the payment day itself belongs to the next period
    @Column(nullable = false, updatable = false)
    private LocalDate periodEnd;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", updatable = false, unique = true)
    private BankTransaction transaction;

    @ElementCollection
    @CollectionTable(name = "savings_interest_period_lines", joinColumns = @JoinColumn(name = "period_id"))
    @OrderBy("startDate, lowerLimit")
    private List<InterestBreakdownLine> lines = new ArrayList<>();

    public static InterestPeriod createNew(
            Account account,
            LocalDate periodStart,
            LocalDate periodEnd,
            List<InterestBreakdownLine> breakdown,
            BankTransaction transaction
    ) {
        if(account == null || account.getAccountType() != AccountType.SAVINGS) {
            throw new IllegalArgumentException("Interest is only paid on a savings account");
        }

        if(periodStart == null || periodEnd == null || !periodStart.isBefore(periodEnd)) {
            throw new IllegalArgumentException("Period start must be before the period end");
        }

        if(breakdown == null) {
            throw new IllegalArgumentException("Breakdown cannot be null");
        }

        InterestPeriod period = new InterestPeriod();
        period.account = account;
        period.periodStart = periodStart;
        period.periodEnd = periodEnd;

        for(InterestBreakdownLine line : breakdown) {
            period.ensureValid(line);
            period.lines.add(line);
        }

        BigDecimal amount = period.getAmount();

        if((amount.signum() > 0) != (transaction != null)) {
            throw new IllegalArgumentException("A transaction is required exactly when interest is paid");
        }

        if(transaction != null) {
            if(transaction.getTransactionType() != TransactionType.SAVINGS_INTEREST) {
                throw new IllegalArgumentException("Interest transaction must be of type SAVINGS_INTEREST");
            }

            if(transaction.getRequestedAmount().compareTo(amount) != 0
                    || transaction.getRequestedCurrency() != account.getCurrency()) {
                throw new IllegalArgumentException("Interest transaction must match the breakdown total and the account currency");
            }
        }

        period.transaction = transaction;

        return period;
    }

    public List<InterestBreakdownLine> getLines() {
        return Collections.unmodifiableList(lines);
    }

    public BigDecimal getAmount() {
        return lines.stream()
                .map(InterestBreakdownLine::getAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    private void ensureValid(InterestBreakdownLine line) {
        if(line == null) {
            throw new IllegalArgumentException("Breakdown line cannot be null");
        }

        if(line.getSchedule().getCurrency() != account.getCurrency()) {
            throw new IllegalArgumentException("A breakdown line's tier must be in the account currency");
        }

        if(line.getStartDate().isBefore(periodStart) || line.getEndDate().isAfter(periodEnd)) {
            throw new IllegalArgumentException("A breakdown line's dates must lie within the period");
        }
    }
}
