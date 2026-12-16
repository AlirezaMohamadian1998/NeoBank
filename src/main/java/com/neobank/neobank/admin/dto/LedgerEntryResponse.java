package com.neobank.neobank.admin.dto;

import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "One leg of a transaction: money into or out of one account, a customer's or the bank's own.")
public record LedgerEntryResponse(
        @Schema(description = "The leg's 32-character reference.", example = "1a3c5e7b9d0f2a4c6e8b0d2f4a6c8e0b")
        String entryReference,

        @Schema(description = "The customer's account or credit card account number; null for a bank account.", example = "40281937465012")
        String accountNumber,

        @Schema(description = "The owning customer's reference; null for a bank account.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
        String customerReference,

        @Schema(description = "What the bank account is for, such as `FX_CLEARING`; null for a customer's account.")
        InternalAccountPurpose internalAccountPurpose,

        @Schema(description = "`CREDIT` puts money in, `DEBIT` takes it out.")
        EntryDirection direction,

        @Schema(description = "The amount, in `currency`.", example = "250.00")
        BigDecimal amount,

        @Schema(description = "The account's currency.")
        CurrencyCode currency,

        @Schema(description = "The account's Ledger balance after this leg; null for a bank account, whose balance is kept apart.", example = "1250.00")
        BigDecimal balanceAfter
) {
}
