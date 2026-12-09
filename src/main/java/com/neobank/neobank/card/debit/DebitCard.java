package com.neobank.neobank.card.debit;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.Card;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccount;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.YearMonth;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "debit_cards")
public class DebitCard extends Card {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false, updatable = false)
    private Account fundingAccount;

    private DebitCard(
            String cardReference,
            String lastFourDigits,
            YearMonth expiry,
            YearMonth now,
            Account account,
            CardSpendingLimits spendingLimits
    ) {
        super(cardReference, lastFourDigits, expiry, now, spendingLimits);

        this.fundingAccount = account;
    }

    @Override
    public Customer getOwner() {
        return fundingAccount.getCustomer();
    }

    @Override
    public LedgerAccount getLinkedLedgerAccount() {
        return fundingAccount.getLedgerAccount();
    }

    @Override
    public String getLinkedAccountNumber() {
        return fundingAccount.getAccountNumber();
    }

    public static DebitCard createNew(
            String reference,
            String lastFourDigits,
            YearMonth expiry,
            YearMonth now,
            Account account,
            CardSpendingLimits spendingLimits
    ) {

        if(account == null) {
            throw new IllegalArgumentException("Account cannot be null");
        }

        if(account.getAccountType() != AccountType.CURRENT) {
            throw new InvalidFundingAccountException("Debit cards can only be funded by a current account");
        }

        account.getLedgerAccount().ensureCanDebit();

        return new DebitCard(
                reference,
                lastFourDigits,
                expiry,
                now,
                account,
                spendingLimits
        );
    }
}
