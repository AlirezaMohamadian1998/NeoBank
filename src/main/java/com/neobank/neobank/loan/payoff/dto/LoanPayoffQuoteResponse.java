package com.neobank.neobank.loan.payoff.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A Payoff Quote: what pays off a Loan today.")
public record LoanPayoffQuoteResponse(
        @Schema(description = "The quote's id, to send to `POST .../payoff`.", example = "6b1d9e2f-0a3c-4e5b-9d7f-1a2b3c4d5e6f")
        String quoteId,
        @Schema(description = "The Loan's reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
        String loanReference,
        @Schema(description = "The Loan's currency.")
        CurrencyCode currency,
        @Schema(description = "The scheduled amounts of the Overdue Installments.", example = "0.00")
        BigDecimal overdueAmount,
        @Schema(description = "The Late Fees on those Installments.", example = "0.00")
        BigDecimal lateFees,
        @Schema(description = "The penalty interest on those Installments.", example = "0.00")
        BigDecimal penaltyInterest,
        @Schema(description = "The current period's Installment, in full; zero if already paid.", example = "569.46")
        BigDecimal currentInstallmentAmount,
        @Schema(description = "The principal left after those Installments; no further interest is charged on it.", example = "8880.66")
        BigDecimal remainingPrincipalAfterInstallments,
        @Schema(description = "The amount the Payoff takes: the sum of the parts above.", example = "9450.12")
        BigDecimal payoffAmount,
        @Schema(description = "When the quote stops being valid: the end of today (UTC).", example = "2026-12-10T00:00:00Z")
        Instant expiresAt
) {
}
