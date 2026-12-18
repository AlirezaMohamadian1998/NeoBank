package com.neobank.neobank.credithistory.dto;

import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "How one of the customer's credit accounts has been used and paid.")
public record CreditAccountCreditHistoryResponse(
        @Schema(description = "The credit account's 14-digit number.", example = "51234567890123")
        String creditAccountNumber,

        CurrencyCode currency,

        @Schema(description = "The current Credit Limit.", example = "5000.00")
        BigDecimal creditLimit,

        @Schema(description = "What is owed now; 0.00 when nothing is, or when the customer has a credit balance.", example = "1250.40")
        BigDecimal owed,

        @Schema(description = "The Available credit now.", example = "3749.60")
        BigDecimal availableCredit,

        @Schema(description = "`ACTIVE` while open, `CLOSED` once paid off and closed.")
        LedgerAccountStatus status,

        @Schema(description = "The day the credit account was opened.", example = "2025-11-03")
        LocalDate openedOn,

        @Schema(description = "How many statements the credit account has had.", example = "12")
        int statementCount,

        @Schema(description = "How many statements were paid in full by their due date, or owed nothing.", example = "8")
        int statementsPaidInFull,

        @Schema(description = "How many statements got at least the minimum payment by their due date, but not the closing balance.", example = "2")
        int statementsPartiallyPaid,

        @Schema(description = "How many statements got less than the minimum payment by their due date.", example = "1")
        int statementsMissed,

        @Schema(description = "How many statements aren't paid in full yet and aren't due yet.", example = "1")
        int statementsOpen
) {
}
