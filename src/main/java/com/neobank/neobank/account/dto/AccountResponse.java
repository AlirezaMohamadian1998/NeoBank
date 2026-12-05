package com.neobank.neobank.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.savings.dto.SavingsInterestResponse;
import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;

public record AccountResponse(
        String accountNumber,
        String name,
        AccountType accountType,
        LedgerAccountStatus status,
        CurrencyCode currency,
        BigDecimal balance,
        BigDecimal availableBalance,
        Instant createdAt,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String payoutAccountNumber,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        SavingsInterestResponse savingsInterest
) {
}
