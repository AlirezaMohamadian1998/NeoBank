package com.neobank.neobank.savings.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "A Tier: a band of the Daily Balance with its own annual rate.")
public record InterestTierResponse(
        @Schema(description = "Where the band starts; it ends at the next Tier's lower limit.", example = "10000.00")
        BigDecimal lowerLimit,
        @Schema(description = "The yearly rate on the part of the balance in the band, as a fraction: 0.0150 is 1.5%.", example = "0.0150")
        BigDecimal annualRate
) {
}
