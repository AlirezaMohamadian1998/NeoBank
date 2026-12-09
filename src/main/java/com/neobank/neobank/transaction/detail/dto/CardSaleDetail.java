package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "A Card Sale: a Purchase seen by the merchant.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardSaleDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "When the payment was authorized.", example = "2026-12-08T18:00:00Z")
        Instant authorizedAt,

        @Schema(description = "The refund's transaction reference; left out when not refunded.", example = "1a2b3c4d5e6f708192a3b4c5d6e7f809")
        String refundReference
) implements TransactionDetailResponse {
}
