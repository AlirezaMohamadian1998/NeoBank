package com.neobank.neobank.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "What a Credit Card Application asks for.")
public record CreditCardApplicationDetails(
        @Schema(description = "The credit account's currency.")
        CurrencyCode currency,
        @Schema(description = "The yearly interest rate when applying, as a fraction: 0.2499 is 24.99%. The credit account gets "
                + "this rate on Approval, even if the bank's rates change before then.", example = "0.2499")
        BigDecimal annualInterestRate,
        @Schema(description = "The reference of the credit card issued on Approval; left out until then.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String cardReference
) {
}
