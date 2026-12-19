package com.neobank.neobank.creditaccount.statement.dto;

import com.neobank.neobank.creditaccount.statement.StatementPaymentOutcome;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "A monthly Credit Statement.")
public record CreditStatementResponse(
        @Schema(description = "The statement's reference.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
        String statementReference,

        @Schema(description = "The first day the statement covers.", example = "2026-11-09")
        LocalDate periodStart,

        @Schema(description = "The day the statement closed; the period ends the day before.", example = "2026-12-09")
        LocalDate statementDate,

        @Schema(description = "The day the minimum payment is due.", example = "2027-01-03")
        LocalDate dueDate,

        @Schema(description = "What was owed at the start of the period.", example = "410.00")
        BigDecimal openingBalance,

        @Schema(description = "What was owed at the statement date, interest included.", example = "830.40")
        BigDecimal closingBalance,

        @Schema(description = "The average of each day's balance owed in the period; interest is charged on it.", example = "612.75")
        BigDecimal averageDailyBalance,

        @Schema(description = "The interest this statement charged; zero while statements are paid in full on time.", example = "0.00")
        BigDecimal interestCharged,

        @Schema(description = "The least to pay by the due date to avoid a Late Fee: a percentage of the closing balance, at least a floor, at most the closing balance.", example = "25.00")
        BigDecimal minimumPayment,

        @Schema(description = "The Late Fee charged because this statement's minimum payment was missed; zero if none.", example = "0.00")
        BigDecimal lateFeeCharged,

        @Schema(description = "The Credit Account's currency.")
        CurrencyCode currency,

        @Schema(description = "Repayments and refunds from the statement date through the due date; later payments don't count toward this statement.", example = "830.40")
        BigDecimal paymentsTowardStatement,

        StatementPaymentOutcome paymentOutcome
) {
}
