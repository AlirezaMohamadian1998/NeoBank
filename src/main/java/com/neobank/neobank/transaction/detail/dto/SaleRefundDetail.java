package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A Sale Refund: a card refund seen by the merchant.")
public record SaleRefundDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "The refunded Purchase's transaction reference.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String purchaseReference
) implements TransactionDetailResponse {
}
