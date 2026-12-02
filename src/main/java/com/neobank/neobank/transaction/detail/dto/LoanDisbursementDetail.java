package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record LoanDisbursementDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String loanReference
) implements TransactionDetailResponse {
}
