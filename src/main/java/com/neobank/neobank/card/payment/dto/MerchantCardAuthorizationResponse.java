package com.neobank.neobank.card.payment.dto;

import com.neobank.neobank.card.payment.CardAuthorizationStatus;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "An Authorization to one of the customer's Deposit Accounts, seen as the merchant.")
public record MerchantCardAuthorizationResponse(
        @Schema(description = "The Authorization's reference.", example = "2b4d6f8a0c1e3a5b7d9f1a3c5e7b9d0f")
        String authorizationReference,
        @Schema(description = "Where the Authorization is in its life.")
        CardAuthorizationStatus status,
        @Schema(description = "Always `CREDIT`: the money comes to the customer.", example = "CREDIT")
        EntryDirection direction,
        @Schema(description = "The 14-digit number of the customer's Deposit Account the payment is to.", example = "40281937465099")
        String merchantAccountNumber,
        @Schema(description = "The amount the merchant asked for, in `currency`.", example = "49.90")
        BigDecimal amount,
        @Schema(description = "The currency of the payment.")
        CurrencyCode currency,
        @Schema(description = "The merchant's name as given in the payment.", example = "Corner Coffee")
        String merchantName,
        @Schema(description = "The last four digits of the card used.", example = "4821")
        String cardLastFourDigits,
        @Schema(description = "When the payment was authorized.", example = "2026-12-09T09:30:00Z")
        Instant authorizedAt,
        @Schema(description = "When the Authorization expires if it is neither captured nor released.", example = "2026-12-16T09:30:00Z")
        Instant expiresAt,
        @Schema(description = "The amount captured, in `currency`; null until captured.", example = "49.90")
        BigDecimal capturedAmount,
        @Schema(description = "The Purchase's transaction reference; null until captured.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String purchaseReference,
        @Schema(description = "Whether the captured Purchase was refunded; false until captured.", example = "false")
        boolean purchaseRefunded
) implements CardAuthorizationListItem {}
