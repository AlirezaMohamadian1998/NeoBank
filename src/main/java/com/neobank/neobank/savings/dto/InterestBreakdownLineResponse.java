package com.neobank.neobank.savings.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "What one Tier of one Interest Rate Schedule earned over the days it applied.")
public record InterestBreakdownLineResponse(
        @Schema(description = "The Tier's lower limit.", example = "0.00")
        BigDecimal lowerLimit,
        @Schema(description = "The Tier's yearly rate, as a fraction: 0.0050 is 0.5%.", example = "0.0050")
        BigDecimal annualRate,
        @Schema(description = "The first day counted.", example = "2026-12-04")
        LocalDate startDate,
        @Schema(description = "The day after the last day counted.", example = "2026-12-09")
        LocalDate endDate,
        @Schema(description = "The interest earned, rounded down to the cent.", example = "0.68")
        BigDecimal amount
) {
}
