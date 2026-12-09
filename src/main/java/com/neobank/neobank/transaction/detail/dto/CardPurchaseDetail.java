package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "A Purchase, seen by the cardholder.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardPurchaseDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "When the payment was authorized.", example = "2026-12-08T18:00:00Z")
        Instant authorizedAt,

        @Schema(description = "The merchant's name as given in the payment.", example = "Corner Coffee")
        String merchantName,

        @Schema(description = "The card's reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,

        @Schema(description = "The last four digits of the card.", example = "4821")
        String cardLastFourDigits,

        @Schema(description = "The refund's transaction reference; left out when not refunded.", example = "1a2b3c4d5e6f708192a3b4c5d6e7f809")
        String refundReference
) implements TransactionDetailResponse {
}
