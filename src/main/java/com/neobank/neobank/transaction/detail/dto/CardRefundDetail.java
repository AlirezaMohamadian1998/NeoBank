package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record CardRefundDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String merchantName,

        String cardReference,

        String cardLastFourDigits,

        String purchaseReference
) implements TransactionDetailResponse {
}
