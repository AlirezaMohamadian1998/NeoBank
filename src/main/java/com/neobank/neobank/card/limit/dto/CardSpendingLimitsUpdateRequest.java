package com.neobank.neobank.card.limit.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

@Schema(description = "New spending limits for a card, in its funding account's currency.")
public record CardSpendingLimitsUpdateRequest(
        @Schema(description = "The most one Purchase may be; at most the daily limit and the bank's maximum for the currency.", example = "500.00")
        @NotNull(message = "Per-transaction limit cannot be null")
        @Positive(message = "Per-transaction limit must be a positive number")
        @Digits(integer = 17, fraction = 2, message = "Per-transaction limit must be a valid decimal number")
        BigDecimal perTransactionLimit,

        @Schema(description = "The most the card may spend in one day (UTC); at most the bank's maximum for the currency.", example = "1500.00")
        @NotNull(message = "Daily limit cannot be null")
        @Positive(message = "Daily limit must be a positive number")
        @Digits(integer = 17, fraction = 2, message = "Daily limit must be a valid decimal number")
        BigDecimal dailyLimit
) {
}
