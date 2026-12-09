package com.neobank.neobank.transaction.transfer.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionType;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A completed transfer.")
public record TransferResponse(
        @Schema(description = "The transaction's reference, for `GET /api/transactions/{transactionReference}`.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String transactionReference,

        @Schema(description = "The reference of the entry on the source account.", example = "0a1b2c3d4e5f60718293a4b5c6d7e8f9")
        String sourceEntryReference,

        @Schema(description = "Always `TRANSFER`.", example = "TRANSFER")
        TransactionType transactionType,

        @Schema(description = "The 14-digit number of the account sent from.", example = "40281937465012")
        String sourceAccountNumber,

        @Schema(description = "The 14-digit number of the account paid into.", example = "40281937465099")
        String destinationAccountNumber,

        @Schema(description = "The amount as requested, in `currency`.", example = "75.50")
        BigDecimal amount,

        @Schema(description = "The source account's Ledger balance after the transfer, in its currency.", example = "1124.50")
        BigDecimal sourceBalanceAfter,

        @Schema(description = "The currency of `amount`.")
        CurrencyCode currency,

        @Schema(description = "The note; null if none.", example = "Rent")
        String note,

        @Schema(description = "When the transfer was made.", example = "2026-12-09T09:30:00Z")
        Instant createdAt
) {
}
