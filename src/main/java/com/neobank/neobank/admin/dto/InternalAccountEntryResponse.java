package com.neobank.neobank.admin.dto;

import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "One posting on one of the bank's own accounts, in the account's currency.")
public record InternalAccountEntryResponse(
        @Schema(description = "The posting's 32-character reference.", example = "1a3c5e7b9d0f2a4c6e8b0d2f4a6c8e0b")
        String entryReference,

        @Schema(description = "The transaction it belongs to, for its detail.", example = "9b2e4d6f8a0c1e3b5d7f9a2c4e6b8d0f")
        String transactionReference,

        @Schema(description = "The kind of transaction.")
        TransactionType transactionType,

        @Schema(description = "`CREDIT` or `DEBIT` on this account.")
        EntryDirection direction,

        @Schema(description = "The amount.", example = "250.00")
        BigDecimal amount,

        @Schema(description = "When it was posted.", example = "2026-12-09T08:15:30Z")
        Instant createdAt
) {
}
