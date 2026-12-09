package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A completed Payout.")
public record CreditCardPayoutResponse(
        @Schema(description = "The transaction's reference, for `GET /api/transactions/{transactionReference}`.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String transactionReference,
        @Schema(description = "The card's reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,
        @Schema(description = "The 14-digit number of the card's credit account.", example = "50391827364510")
        String creditAccountNumber,
        @Schema(description = "The 14-digit number of the Current Account paid into.", example = "40281937465012")
        String destinationAccountNumber,
        @Schema(description = "The credit balance taken from the card, in its currency.", example = "45.00")
        BigDecimal debitedAmount,
        @Schema(description = "The card's currency.")
        CurrencyCode debitedCurrency,
        @Schema(description = "The amount paid into the Current Account, in its currency.", example = "45.00")
        BigDecimal creditedAmount,
        @Schema(description = "The Current Account's currency.")
        CurrencyCode creditedCurrency,
        @Schema(description = "The Current Account's Ledger balance afterwards.", example = "1095.00")
        BigDecimal destinationAccountBalanceAfter,
        @Schema(description = "The card's balance afterwards.", example = "0.00")
        BigDecimal creditCardBalanceAfter,
        @Schema(description = "When the Payout was made.", example = "2026-12-09T09:30:00Z")
        Instant createdAt
) {
}
