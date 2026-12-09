package com.neobank.neobank.transaction.deposit.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionType;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A completed deposit.")
public record DepositResponse(
        @Schema(description = "The transaction's reference, for `GET /api/transactions/{transactionReference}`.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String transactionReference,

        @Schema(description = "The reference of the entry on the account.", example = "0a1b2c3d4e5f60718293a4b5c6d7e8f9")
        String entryReference,

        @Schema(description = "Always `DEPOSIT`.", example = "DEPOSIT")
        TransactionType transactionType,

        @Schema(description = "The 14-digit number of the account paid into.", example = "40281937465012")
        String accountNumber,

        @Schema(description = "The amount credited, in the account's currency.", example = "250.00")
        BigDecimal amount,

        @Schema(description = "The account's currency.")
        CurrencyCode currency,

        @Schema(description = "The account's Ledger balance after the deposit.", example = "1500.00")
        BigDecimal balanceAfter,

        @Schema(description = "The note; null if none.", example = "Salary")
        String note,

        @Schema(description = "When the deposit was made.", example = "2026-12-09T09:30:00Z")
        Instant createdAt
) {
}
