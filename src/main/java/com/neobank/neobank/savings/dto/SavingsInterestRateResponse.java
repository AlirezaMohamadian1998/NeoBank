package com.neobank.neobank.savings.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "The Interest Rate Schedule in force for one currency.")
public record SavingsInterestRateResponse(
        @Schema(description = "The currency the schedule applies to.")
        CurrencyCode currency,
        @Schema(description = "The day the schedule took effect.", example = "2026-12-04")
        LocalDate effectiveDate,
        @Schema(description = "The Minimum Balance: a day whose Daily Balance is below it earns nothing.", example = "250.00")
        BigDecimal minimumBalance,
        @Schema(description = "The Tiers, lowest lower limit first.")
        List<InterestTierResponse> tiers
) {
}
