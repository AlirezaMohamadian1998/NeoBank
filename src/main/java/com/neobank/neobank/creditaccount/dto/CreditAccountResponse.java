package com.neobank.neobank.creditaccount.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "A Credit Account with its figures and cards.")
public record CreditAccountResponse(
        @Schema(description = "The Credit Account's 14-digit number.", example = "50391827364510")
        String accountNumber,

        @Schema(description = "The most that can be owed on the account.", example = "5000.00")
        BigDecimal creditLimit,

        @Schema(description = "The Ledger balance: what is owed. Negative when the customer has paid in more than they owe.", example = "830.40")
        BigDecimal balance,

        @Schema(description = "The Available Credit: the Credit Limit minus the balance and active Holds.", example = "4119.60")
        BigDecimal availableCredit,

        @Schema(description = "The yearly interest rate, as a fraction: 0.2499 is 24.99%.", example = "0.2499")
        BigDecimal annualInterestRate,

        @Schema(description = "Open Credit Accounts only: the day the next Credit Statement closes. Left out once closed.", example = "2027-01-09")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        LocalDate nextStatementDate,

        @Schema(description = "The Credit Account's currency.")
        CurrencyCode currency,

        @Schema(description = "When the Credit Account was closed; left out until closed.", example = "2026-12-10T10:00:00Z")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant closedAt,

        @Schema(description = "The credit cards linked to this Credit Account, newest first.")
        List<CreditAccountCardResponse> cards
) {
}
