package com.neobank.neobank.savings.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "Accrued Interest on a Savings Account: earned in the current Interest Period, not yet paid.")
public record SavingsInterestResponse(
        @Schema(description = "The Accrued Interest so far: the sum of the breakdown.", example = "4.37")
        BigDecimal accruedInterest,
        @Schema(description = "The Accrued Interest per Tier and schedule; empty before anything is earned.")
        List<InterestBreakdownLineResponse> accruedBreakdown,
        @Schema(description = "The day the Interest Payment is made.", example = "2027-01-04")
        LocalDate nextPaymentDate
) {
}
