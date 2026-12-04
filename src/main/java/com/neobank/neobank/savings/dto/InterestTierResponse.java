package com.neobank.neobank.savings.dto;

import java.math.BigDecimal;

public record InterestTierResponse(
        BigDecimal lowerLimit,
        BigDecimal annualRate
) {
}
