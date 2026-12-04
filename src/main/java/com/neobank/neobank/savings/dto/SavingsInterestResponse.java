package com.neobank.neobank.savings.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record SavingsInterestResponse(
        BigDecimal accruedInterest,
        List<InterestBreakdownLineResponse> accruedBreakdown,
        LocalDate nextPaymentDate
) {
}
