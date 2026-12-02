package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;

public record LoanRepaymentDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String loanReference,

        LoanInstallmentResponse installment
) implements TransactionDetailResponse {
}
