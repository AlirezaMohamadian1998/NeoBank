package com.neobank.neobank.card.credit.dto;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsResponse;
import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

@Schema(description = "A credit card and its credit account.")
public record CreditCardRetrieveResponse(
        @Schema(description = "The card's reference, to manage it with.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,
        @Schema(description = "The last four digits of the card number.", example = "7731")
        String lastFourDigits,
        @Schema(description = "Where the card is in its life.")
        CardStatus status,
        @Schema(description = "The last month the card can be used, as `YYYY-MM`.", example = "2030-12")
        YearMonth expirationYearMonth,
        @Schema(description = "The 14-digit number of the card's credit account.", example = "50391827364510")
        String creditAccountNumber,
        @Schema(description = "The most that can be owed on the card.", example = "5000.00")
        BigDecimal creditLimit,
        @Schema(description = "The Ledger balance: what is owed. Negative when the customer has paid in more than they owe.", example = "830.40")
        BigDecimal balance,
        @Schema(description = "The Available credit: the credit limit minus the balance and active Holds.", example = "4119.60")
        BigDecimal availableCredit,
        @Schema(description = "The yearly interest rate, as a fraction: 0.2499 is 24.99%.", example = "0.2499")
        BigDecimal annualInterestRate,
        @Schema(description = "The day the next statement closes.", example = "2027-01-09")
        LocalDate nextStatementDate,
        @Schema(description = "The credit account's currency.")
        CurrencyCode currency,
        @Schema(description = "The card's limits and what it spent today.")
        CardSpendingLimitsResponse spendingLimits
) {
}
