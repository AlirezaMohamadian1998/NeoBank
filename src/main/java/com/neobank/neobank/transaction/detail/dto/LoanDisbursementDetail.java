package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A Loan's Disbursement.")
public record LoanDisbursementDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "The Loan's reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
        String loanReference
) implements TransactionDetailResponse {
}
