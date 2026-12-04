package com.neobank.neobank.savings.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record SavingsInterestRateResponse(
        CurrencyCode currency,
        LocalDate effectiveDate,
        BigDecimal minimumBalance,
        List<InterestTierResponse> tiers
) {
}
