package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;

import java.math.BigDecimal;
import java.util.List;

public record LoanPayoffDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        String loanReference,

        BigDecimal principal,

        BigDecimal interest,

        BigDecimal lateFee,

        BigDecimal penaltyInterest,

        List<LoanInstallmentResponse> installments
) implements TransactionDetailResponse {
}
