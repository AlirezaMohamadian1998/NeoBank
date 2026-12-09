package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

@Schema(description = "A Loan's Payoff.")
public record LoanPayoffDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "The Loan's reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
        String loanReference,

        @Schema(description = "The principal the Payoff paid.", example = "9450.12")
        BigDecimal principal,

        @Schema(description = "The interest of the Installments it settled.", example = "102.28")
        BigDecimal interest,

        @Schema(description = "The Late Fees it paid.", example = "0.00")
        BigDecimal lateFee,

        @Schema(description = "The penalty interest it paid.", example = "0.00")
        BigDecimal penaltyInterest,

        @Schema(description = "The overdue, due and current Installments it settled; later ones carried no interest.")
        List<LoanInstallmentResponse> installments
) implements TransactionDetailResponse {
}
