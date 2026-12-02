package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record SaleRefundDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String purchaseReference
) implements TransactionDetailResponse {
}
