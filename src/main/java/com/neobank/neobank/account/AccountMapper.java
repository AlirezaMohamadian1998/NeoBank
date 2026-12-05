package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.account.dto.CreateAccountRequest;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.savings.dto.SavingsInterestResponse;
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
                account.getPayoutAccount() == null ? null : account.getPayoutAccount().getAccountNumber(),
                savingsInterest
        );
    }
}
