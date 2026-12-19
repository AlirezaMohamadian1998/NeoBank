package com.neobank.neobank.creditaccount.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A completed Repayment.")
public record CreditAccountRepaymentResponse(
        @Schema(description = "The transaction's reference, for `GET /api/transactions/{transactionReference}`.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String transactionReference,
        @Schema(description = "The 14-digit number of the Credit Account.", example = "50391827364510")
        String creditAccountNumber,
        @Schema(description = "The 14-digit number of the Current Account paid from.", example = "40281937465012")
        String sourceAccountNumber,
        @Schema(description = "The amount taken from the Current Account, in its currency.", example = "200.00")
        BigDecimal debitedAmount,
        @Schema(description = "The Current Account's currency.")
        CurrencyCode debitedCurrency,
        @Schema(description = "The amount paid into the Credit Account, in its currency.", example = "200.00")
        BigDecimal creditedAmount,
        @Schema(description = "The Credit Account's currency.")
        CurrencyCode creditedCurrency,
        @Schema(description = "The Current Account's Ledger balance afterwards.", example = "1050.00")
        BigDecimal sourceAccountBalanceAfter,
        @Schema(description = "What is owed on the Credit Account afterwards.", example = "630.40")
        BigDecimal creditAccountBalanceAfter,
        @Schema(description = "When the Repayment was made.", example = "2026-12-09T09:30:00Z")
        Instant createdAt
) {
}
