package com.neobank.neobank.loan.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "The terms of a new Loan in one currency.")
public record LoanCurrencyTermsResponse(
        @Schema(description = "The Loan's currency.")
        CurrencyCode currency,
        @Schema(description = "The least that can be lent.", example = "500.00")
        BigDecimal minPrincipal,
        @Schema(description = "The most that can be lent.", example = "50000.00")
        BigDecimal maxPrincipal,
        @Schema(description = "The Late Fee for an Installment, at most the Installment's amount.", example = "25.00")
        BigDecimal lateFee,
        @Schema(description = "The rate for each range of terms, shortest first.")
        List<LoanRateBandResponse> rateBands
) {
}
