package com.neobank.neobank.loan.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "The fixed rate for terms up to `maxTermMonths`, longer than the previous band's.")
public record LoanRateBandResponse(
        @Schema(description = "The longest term in the band, in months.", example = "12")
        int maxTermMonths,
        @Schema(description = "The fixed yearly interest rate, as a fraction: 0.0999 is 9.99%.", example = "0.0999")
        BigDecimal annualInterestRate
) {
}
