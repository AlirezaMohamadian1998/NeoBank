package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TransactionSummary(
        @Schema(description = "The transaction's reference.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String transactionReference,

        @Schema(description = "What kind of transaction it is.")
        TransactionType transactionType,

        @Schema(description = "Where the transaction is.")
        TransactionStatus status,

        @Schema(description = "When the transaction was posted.", example = "2026-12-09T09:30:00Z")
        Instant createdAt,

        @Schema(description = "The note given with it; left out when none.", example = "Rent")
        String note,

        @Schema(description = "The amount the transaction was made for, in `requestedCurrency`.", example = "45.00")
        BigDecimal requestedAmount,

        @Schema(description = "The currency the transaction was made in.")
        CurrencyCode requestedCurrency,

        @Schema(description = "The rates used when money was converted; left out when not.")
        FxRatesResponse fx,

        @Schema(description = "The transaction's entries on the customer's own accounts.")
        List<TransactionEntryResponse> entries
) {
}
