package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.YearMonth;

@Schema(description = "A credit card.")
public record CreditCardRetrieveResponse(
        @Schema(description = "The card's reference, to manage it with.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,
        @Schema(description = "The last four digits of the card number.", example = "7731")
        String lastFourDigits,
        @Schema(description = "Where the card is in its life.")
        CardStatus status,
        @Schema(description = "The last month the card can be used, as `YYYY-MM`.", example = "2030-12")
        YearMonth expirationYearMonth,
        @Schema(description = "The 14-digit number of the card's Credit Account.", example = "50391827364510")
        String creditAccountNumber,
        @Schema(description = "The card's limits and what it spent today.")
        CardSpendingLimitsResponse spendingLimits
) {
}
