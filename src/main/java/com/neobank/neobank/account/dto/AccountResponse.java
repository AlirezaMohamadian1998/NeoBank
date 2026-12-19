package com.neobank.neobank.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.savings.dto.SavingsInterestResponse;
import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A Deposit Account.")
public record AccountResponse(
        @Schema(description = "The account's 14-digit number.", example = "40281937465012")
        String accountNumber,

        @Schema(description = "The name the customer gave the account; null if none.", example = "Holiday savings")
        String name,

        @Schema(description = "Current Account or Savings Account.")
        AccountType accountType,

        @Schema(description = "Whether money can move in and out.")
        LedgerAccountStatus status,

        @Schema(description = "The account's currency.")
        CurrencyCode currency,

        @Schema(description = "The Ledger balance: the money actually posted.", example = "1250.00")
        BigDecimal balance,

        @Schema(description = "The Available balance: the Ledger balance minus active Holds, what the customer can spend.", example = "1200.00")
        BigDecimal availableBalance,

        @Schema(description = "When the account was opened.", example = "2026-12-09T08:15:30Z")
        Instant createdAt,

        @Schema(description = "When the account was closed; left out until closed.", example = "2026-12-10T10:00:00Z")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant closedAt,

        @Schema(description = "Closed accounts only: the Payout Account the balance went to. Left out otherwise.", example = "40281937465099")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String payoutAccountNumber,

        @Schema(description = "Open Savings Accounts only: the Savings Interest so far. Left out otherwise.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        SavingsInterestResponse savingsInterest
) {
}
