package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardPurchaseDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String merchantName,

        String cardReference,

        String cardLastFourDigits,

        String refundReference
) implements TransactionDetailResponse {
}
