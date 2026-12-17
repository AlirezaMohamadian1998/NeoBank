package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A closed credit card and credit account.")
public record CreditAccountClosingResponse(
        @Schema(description = "The card's reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,
        @Schema(description = "The 14-digit number of the closed credit account.", example = "50391827364510")
        String creditAccountNumber,
        @Schema(description = "The 14-digit number of the Current Account that paid off the card.", example = "40281937465012")
        String payoffAccountNumber,
        @Schema(description = "The reference of the closing statement.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
        String closingStatementReference,
        @Schema(description = "The interest charged on closing.", example = "6.12")
        BigDecimal interestCharged,
        @Schema(description = "The card's currency.")
        CurrencyCode currency,
        @Schema(description = "When the card was closed.", example = "2026-12-09T10:00:00Z")
        Instant closedAt
) {
}
