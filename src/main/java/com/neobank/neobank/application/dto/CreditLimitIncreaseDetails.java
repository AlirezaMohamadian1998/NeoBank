package com.neobank.neobank.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "What a Credit Limit Increase asks for.")
public record CreditLimitIncreaseDetails(
        @Schema(description = "The 14-digit number of the credit account whose limit would rise.", example = "51234567890123")
        String creditAccountNumber,
        @Schema(description = "The credit account's currency.")
        CurrencyCode currency,
        @Schema(description = "The Credit Limit the customer asked for.", example = "8000.00")
        BigDecimal requestedCreditLimit,
        @Schema(description = "The Credit Limit the Admin approved, at most the requested one; left out until Approval.", example = "7000.00")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal approvedCreditLimit
) {
}
