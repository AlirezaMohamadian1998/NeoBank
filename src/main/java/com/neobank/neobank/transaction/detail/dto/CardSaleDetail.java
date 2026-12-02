package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardSaleDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String refundReference
) implements TransactionDetailResponse {
}
