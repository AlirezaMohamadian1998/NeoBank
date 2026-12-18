package com.neobank.neobank.creditaccount.payoff.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A Payoff Quote: what pays off and closes a Credit Account today.")
public record PayoffQuoteResponse(
        @Schema(description = "The quote's id, to send to `POST .../close`.", example = "6b1d9e2f-0a3c-4e5b-9d7f-1a2b3c4d5e6f")
        String quoteId,

        @Schema(description = "The Credit Account's 14-digit number.", example = "50391827364510")
        String creditAccountNumber,

        @Schema(description = "The Credit Account's currency.")
        CurrencyCode currency,

        @Schema(description = "What is owed now: the Ledger balance.", example = "830.40")
        BigDecimal balance,

        @Schema(description = "Interest since the last statement, charged on closing.", example = "6.12")
        BigDecimal accruedInterest,

        @Schema(description = "The amount the Payoff takes: `balance` plus `accruedInterest`. Negative when the customer has a credit balance, which is paid out instead.", example = "836.52")
        BigDecimal payoffAmount,

        @Schema(description = "When the quote stops being valid: the end of today (UTC).", example = "2026-12-10T00:00:00Z")
        Instant expiresAt
) {
}
