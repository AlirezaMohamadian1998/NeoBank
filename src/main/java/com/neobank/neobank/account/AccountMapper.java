package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountClosingPayoutResponse;
import com.neobank.neobank.account.dto.AccountClosingResponse;
import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.account.dto.CreateAccountRequest;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.savings.dto.SavingsInterestResponse;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import lombok.experimental.UtilityClass;

@UtilityClass
public class AccountMapper {

    public static Account toAccountEntity(
            CreateAccountRequest request,
            String accountNumber,
            String ledgerReference,
            Customer customer
    ) {
        if (request == null) {
            throw new IllegalArgumentException("Request cannot be null");
        }

        return Account.createNew(
                accountNumber,
                ledgerReference,
                request.name(),
                request.accountType(),
                customer,
                request.currency()
        );
    }

    public static AccountResponse toResponse(Account account, SavingsInterestResponse savingsInterest) {
        if (account == null) {
            throw new IllegalArgumentException("Account cannot be null");
        }

        return new AccountResponse(
                account.getAccountNumber(),
                account.getName(),
                account.getAccountType(),
                account.getStatus(),
                account.getCurrency(),
                account.getBalance(),
                account.getAvailableBalance(),
                account.getCreatedAt(),
                account.getClosedAt(),
                account.getPayoutAccount() == null ? null : account.getPayoutAccount().getAccountNumber(),
                savingsInterest
        );
    }

    public static AccountClosingResponse toClosingResponse(Account account, BankTransaction payout) {
        return new AccountClosingResponse(
                account.getAccountNumber(),
                account.getClosedAt(),
                account.getPayoutAccount().getAccountNumber(),
                payout == null ? null : toPayoutResponse(payout)
        );
    }

    private static AccountClosingPayoutResponse toPayoutResponse(BankTransaction payout) {
        LedgerEntry debit = payout.getEntry(EntryDirection.DEBIT);
        LedgerEntry credit = payout.getEntry(EntryDirection.CREDIT);

        return new AccountClosingPayoutResponse(
                payout.getReference(),
                debit.getAmount(),
                debit.getCurrency(),
                credit.getAmount(),
                credit.getCurrency(),
                payout.getFxInfo() == null ? null : payout.getFxInfo().getRate(CurrencyContext.DESTINATION)
        );
    }
}
