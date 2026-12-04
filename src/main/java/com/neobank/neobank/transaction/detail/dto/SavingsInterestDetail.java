package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.neobank.neobank.savings.dto.InterestBreakdownLineResponse;

import java.time.LocalDate;
import java.util.List;

public record SavingsInterestDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        LocalDate periodStart,

        LocalDate periodEnd,

        List<InterestBreakdownLineResponse> breakdown
) implements TransactionDetailResponse {
}
