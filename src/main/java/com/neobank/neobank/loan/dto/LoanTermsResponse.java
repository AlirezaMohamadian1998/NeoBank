package com.neobank.neobank.loan.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "The terms a new Loan is given on.")
public record LoanTermsResponse(
        @Schema(description = "The shortest term, in months.", example = "6")
        int minTermMonths,
        @Schema(description = "The longest term, in months.", example = "60")
        int maxTermMonths,
        @Schema(description = "The most active Loans a customer can have at once.", example = "2")
        int maxActiveLoans,
        @Schema(description = "How many days after its due date an unpaid Installment is charged the Late Fee.", example = "5")
        int lateFeeGraceDays,
        @Schema(description = "Added to the Loan's rate for penalty interest on Overdue Installments, as a fraction: 0.05 is 5 percentage points.", example = "0.05")
        BigDecimal penaltyInterestMargin,
        @Schema(description = "The terms for each currency a Loan can be taken in.")
        List<LoanCurrencyTermsResponse> currencies
) {
}
