package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "The terms of a new credit card in one currency.")
public record CreditCardCurrencyTermsResponse(
        @Schema(description = "The card's currency.")
        CurrencyCode currency,
        @Schema(description = "The bank's usual credit limit for a new card, the most that can be owed on it; the Admin approving the card may set another.", example = "5000.00")
        BigDecimal creditLimit,
        @Schema(description = "The yearly interest rate, as a fraction: 0.2499 is 24.99%.", example = "0.2499")
        BigDecimal annualInterestRate,
        @Schema(description = "The least a minimum payment is, unless the closing balance is lower.", example = "25.00")
        BigDecimal minimumPaymentFloor,
        @Schema(description = "The Late Fee charged when a statement's minimum payment is missed.", example = "25.00")
        BigDecimal lateFee
) {
}
