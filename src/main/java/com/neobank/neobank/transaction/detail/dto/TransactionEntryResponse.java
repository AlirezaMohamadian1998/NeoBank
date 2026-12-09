package com.neobank.neobank.transaction.detail.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "One account's side of a transaction.")
public record TransactionEntryResponse(
        @Schema(description = "The entry's reference.", example = "0a1b2c3d4e5f60718293a4b5c6d7e8f9")
        String entryReference,

        @Schema(description = "The 14-digit number of the customer's account.", example = "40281937465012")
        String accountNumber,

        @Schema(description = "Whether money came into the account (`CREDIT`) or left it (`DEBIT`).")
        EntryDirection direction,

        @Schema(description = "The amount that moved on the account, in its currency; always positive.", example = "45.00")
        BigDecimal amount,

        @Schema(description = "The account's currency.")
        CurrencyCode currency,

        @Schema(description = "The account's Ledger balance after the entry.", example = "1250.00")
        BigDecimal balanceAfter
) {
}
