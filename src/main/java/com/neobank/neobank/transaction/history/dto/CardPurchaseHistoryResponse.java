package com.neobank.neobank.transaction.history.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionType;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A Purchase, seen by the cardholder.")
public record CardPurchaseHistoryResponse(
        @Schema(description = "The 14-digit number of the customer's account this line is on.", example = "40281937465012")
        String accountNumber,

        @Schema(description = "The reference of this account's entry in the transaction.", example = "0a1b2c3d4e5f60718293a4b5c6d7e8f9")
        String entryReference,

        @Schema(description = "The transaction's reference, for `GET /api/transactions/{transactionReference}`.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String transactionReference,

        @Schema(description = "What kind of transaction it is.")
        TransactionType transactionType,

        @Schema(description = "Whether money came into the account (`CREDIT`) or left it (`DEBIT`).")
        EntryDirection direction,

        @Schema(description = "The amount that moved on this account, in its currency; always positive, `direction` gives the way.", example = "45.00")
        BigDecimal appliedAmount,

        @Schema(description = "The account's currency.")
        CurrencyCode accountCurrency,

        @Schema(description = "The amount the transaction was made for, in `requestedCurrency`.", example = "45.00")
        BigDecimal requestedAmount,

        @Schema(description = "The currency the transaction was made in; it differs from `accountCurrency` when money was converted.")
        CurrencyCode requestedCurrency,

        @Schema(description = "The account's Ledger balance after this line.", example = "1250.00")
        BigDecimal balanceAfter,

        @Schema(description = "When the transaction was posted.", example = "2026-12-09T09:30:00Z")
        Instant createdAt,

        @Schema(description = "When the payment was authorized; the line itself is from the capture.", example = "2026-12-08T18:00:00Z")
        Instant authorizedAt,

        @Schema(description = "The merchant's name as given in the payment.", example = "Corner Coffee")
        String merchantName,

        @Schema(description = "Whether the Purchase has been refunded.", example = "false")
        boolean refunded
) implements TransactionHistoryItem {
}
