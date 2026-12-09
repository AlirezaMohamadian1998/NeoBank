package com.neobank.neobank.card.payment.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A refunded Purchase.")
public record CardRefundResponse(
        @Schema(description = "The refund transaction's reference.", example = "1a2b3c4d5e6f708192a3b4c5d6e7f809")
        String refundReference,
        @Schema(description = "The refunded Purchase's transaction reference.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String purchaseReference,
        @Schema(description = "The Purchase's amount, in its currency.", example = "45.00")
        BigDecimal requestedAmount,
        @Schema(description = "The Purchase's currency.")
        CurrencyCode requestedCurrency,
        @Schema(description = "The amount taken from the merchant's account, in its currency.", example = "45.00")
        BigDecimal debitedAmount,
        @Schema(description = "The merchant's account's currency.")
        CurrencyCode debitedCurrency,
        @Schema(description = "The merchant's account's Ledger balance afterwards.", example = "3000.00")
        BigDecimal balanceAfter,
        @Schema(description = "The merchant's name as given in the Purchase.", example = "Corner Coffee")
        String merchantName,
        @Schema(description = "The 14-digit number of the merchant's account.", example = "40281937465099")
        String merchantAccountNumber,
        @Schema(description = "The last four digits of the card that made the Purchase.", example = "4821")
        String cardLastFourDigits,
        @Schema(description = "When the refund was made.", example = "2026-12-11T12:00:00Z")
        Instant createdAt
) {}
