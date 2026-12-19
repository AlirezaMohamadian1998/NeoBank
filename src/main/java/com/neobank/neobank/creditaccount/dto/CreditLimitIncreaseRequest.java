package com.neobank.neobank.creditaccount.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

@Schema(description = "A Credit Limit Increase.")
public record CreditLimitIncreaseRequest(
        @Schema(description = "The Credit Limit the customer would like, in the Credit Account's currency, with at most 2 decimals; "
                + "above the current limit.", example = "8000.00")
        @NotNull(message = "Requested credit limit cannot be null")
        @Positive(message = "Requested credit limit must be a positive number")
        @Digits(integer = 17, fraction = 2, message = "Requested credit limit must be a valid decimal number")
        BigDecimal requestedCreditLimit
) {
}
