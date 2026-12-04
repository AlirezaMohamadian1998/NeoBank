package com.neobank.neobank.savings.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record InterestBreakdownLineResponse(
        BigDecimal lowerLimit,
        BigDecimal annualRate,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal amount
) {
}
