package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A Payoff Quote: what pays off and closes a credit card today.")
public record PayoffQuoteResponse(
        @Schema(description = "The quote's id, to send to `POST .../close`.", example = "6b1d9e2f-0a3c-4e5b-9d7f-1a2b3c4d5e6f")
        String quoteId,
        @Schema(description = "The card's reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,
        @Schema(description = "The card's currency.")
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
