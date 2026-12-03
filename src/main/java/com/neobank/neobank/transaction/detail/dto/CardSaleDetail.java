package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardSaleDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        Instant authorizedAt,

        String refundReference
) implements TransactionDetailResponse {
}
