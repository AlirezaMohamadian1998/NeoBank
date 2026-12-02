package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record TransactionDetail(
        @JsonUnwrapped
        TransactionSummary summary
) implements TransactionDetailResponse {
}
