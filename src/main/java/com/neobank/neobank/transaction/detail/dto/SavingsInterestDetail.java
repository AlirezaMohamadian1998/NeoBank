package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.neobank.neobank.savings.dto.InterestBreakdownLineResponse;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "A Savings Interest Payment.")
public record SavingsInterestDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "The first day of the Interest Period.", example = "2026-11-04")
        LocalDate periodStart,

        @Schema(description = "The day after the period's last day: the payment day.", example = "2026-12-04")
        LocalDate periodEnd,

        @Schema(description = "What each Tier of each schedule earned.")
        List<InterestBreakdownLineResponse> breakdown
) implements TransactionDetailResponse {
}
