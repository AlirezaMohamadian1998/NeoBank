package com.neobank.neobank.card.credit.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

@Schema(description = "A lower Credit Limit for the card's credit account.")
public record CreditLimitReductionRequest(
        @Schema(
                description = "The new Credit Limit, in the credit account's currency, with at most 2 decimals; below the current "
                        + "limit and at least what is owed plus what is on hold.",
                example = "3000.00"
        )
        @NotNull(message = "Credit limit cannot be null")
        @Positive(message = "Credit limit must be a positive number")
        @Digits(integer = 17, fraction = 2, message = "Credit limit must be a valid decimal number")
        BigDecimal creditLimit
) {
}
