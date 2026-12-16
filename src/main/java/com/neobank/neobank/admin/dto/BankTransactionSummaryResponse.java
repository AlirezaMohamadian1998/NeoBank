package com.neobank.neobank.admin.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "One transaction in the Admin's list of every transaction.")
public record BankTransactionSummaryResponse(
        @Schema(description = "The transaction's 32-character reference, for its detail.", example = "9b2e4d6f8a0c1e3b5d7f9a2c4e6b8d0f")
        String transactionReference,

        @Schema(description = "The kind of transaction.")
        TransactionType transactionType,

        @Schema(description = "Where the transaction is.")
        TransactionStatus status,

        @Schema(description = "When it was made.", example = "2026-12-09T08:15:30Z")
        Instant createdAt,

        @Schema(description = "The amount asked for, in `requestedCurrency`.", example = "250.00")
        BigDecimal requestedAmount,

        @Schema(description = "The currency it was asked in.")
        CurrencyCode requestedCurrency
) {
}
