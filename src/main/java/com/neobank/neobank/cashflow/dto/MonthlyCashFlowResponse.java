package com.neobank.neobank.cashflow.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.YearMonth;

@Schema(description = "The money that came into and went out of a Deposit Account in one calendar month, in UTC.")
public record MonthlyCashFlowResponse(
        @Schema(type = "string", description = "The month, as yyyy-MM.", example = "2026-03")
        YearMonth month,

        @Schema(description = "Everything that came in, except transfers from the customer's other Deposit Accounts.", example = "45000.00")
        BigDecimal moneyIn,

        @Schema(description = "Everything that went out, except transfers to the customer's other Deposit Accounts.", example = "38250.40")
        BigDecimal moneyOut
) {
}
