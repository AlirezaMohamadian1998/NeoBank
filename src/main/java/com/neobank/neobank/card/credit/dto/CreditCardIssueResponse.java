package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.YearMonth;

@Schema(description = "A newly issued credit card, still `INACTIVE`.")
public record CreditCardIssueResponse(
        @Schema(description = "The card's reference, to manage it with.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,
        @Schema(description = "The last month the card can be used, as `YYYY-MM`.", example = "2030-12")
        YearMonth expirationYearMonth,
        @Schema(description = "The last four digits of the card number.", example = "7731")
        String lastFourDigits,
        @Schema(description = "The 14-digit number of the card's credit account.", example = "50391827364510")
        String creditAccountNumber,
        @Schema(description = "The most that can be owed on the card.", example = "5000.00")
        BigDecimal creditLimit,
        @Schema(description = "The credit account's currency.")
        CurrencyCode currency
) {
}
