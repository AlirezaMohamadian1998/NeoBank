package com.neobank.neobank.creditaccount.payoff.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A closed Credit Account.")
public record CreditAccountClosingResponse(
        @Schema(description = "The 14-digit number of the closed Credit Account.", example = "50391827364510")
        String creditAccountNumber,

        @Schema(description = "The 14-digit number of the Current Account that paid off the Credit Account.", example = "40281937465012")
        String payoffAccountNumber,

        @Schema(description = "The reference of the closing statement.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
        String closingStatementReference,

        @Schema(description = "The interest charged on closing.", example = "6.12")
        BigDecimal interestCharged,

        @Schema(description = "The Credit Account's currency.")
        CurrencyCode currency,

        @Schema(description = "When the Credit Account was closed.", example = "2026-12-09T10:00:00Z")
        Instant closedAt
) {
}
