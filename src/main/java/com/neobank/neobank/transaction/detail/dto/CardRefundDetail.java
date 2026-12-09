package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A card refund, seen by the cardholder.")
public record CardRefundDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "The merchant's name as given in the Purchase.", example = "Corner Coffee")
        String merchantName,

        @Schema(description = "The card's reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,

        @Schema(description = "The last four digits of the card.", example = "4821")
        String cardLastFourDigits,

        @Schema(description = "The refunded Purchase's transaction reference.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String purchaseReference
) implements TransactionDetailResponse {
}
