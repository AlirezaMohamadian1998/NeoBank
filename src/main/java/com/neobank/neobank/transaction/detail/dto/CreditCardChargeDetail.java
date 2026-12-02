package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record CreditCardChargeDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String statementReference
) implements TransactionDetailResponse {
}
