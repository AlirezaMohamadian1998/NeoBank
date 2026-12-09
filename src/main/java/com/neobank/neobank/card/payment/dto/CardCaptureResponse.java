package com.neobank.neobank.card.payment.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "A captured Authorization: the merchant's Card Sale.")
public record CardCaptureResponse(
        @Schema(description = "The Authorization's reference.", example = "2b4d6f8a0c1e3a5b7d9f1a3c5e7b9d0f")
        String authorizationReference,
        @Schema(description = "The Purchase's transaction reference, to refund it with.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String purchaseReference,
        @Schema(description = "The amount authorized, in `currency`.", example = "49.90")
        BigDecimal authorizedAmount,
        @Schema(description = "The amount captured, in `currency`.", example = "45.00")
        BigDecimal capturedAmount,
        @Schema(description = "The currency of the payment.")
        CurrencyCode currency,
        @Schema(description = "The amount paid into the merchant's account, in its currency.", example = "45.00")
        BigDecimal creditedAmount,
        @Schema(description = "The merchant's account's currency.")
        CurrencyCode creditedCurrency,
        @Schema(description = "The merchant's account's Ledger balance afterwards.", example = "3045.00")
        BigDecimal balanceAfter,
        @Schema(description = "The merchant's name as given in the payment.", example = "Corner Coffee")
        String merchantName,
        @Schema(description = "The 14-digit number of the merchant's account.", example = "40281937465099")
        String merchantAccountNumber,
        @Schema(description = "The last four digits of the card used.", example = "4821")
        String cardLastFourDigits,
        @Schema(description = "When the Authorization was captured.", example = "2026-12-10T08:00:00Z")
        Instant createdAt
) {}
