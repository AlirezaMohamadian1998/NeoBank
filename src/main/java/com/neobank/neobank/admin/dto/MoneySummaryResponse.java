package com.neobank.neobank.admin.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "The bank's money in one currency over a period, summed from the postings on its own accounts.")
public record MoneySummaryResponse(
        @Schema(description = "The currency.")
        CurrencyCode currency,

        @Schema(description = "Money that came into the bank from outside, such as deposits.", example = "15000.00")
        BigDecimal moneyIn,

        @Schema(description = "Money that left the bank, such as withdrawals.", example = "4200.00")
        BigDecimal moneyOut,

        @Schema(description = "Interest the bank earned from customers, net of reversals.", example = "310.40")
        BigDecimal interestIncome,

        @Schema(description = "Fees the bank earned, net of refunds.", example = "85.00")
        BigDecimal feeIncome,

        @Schema(description = "Interest the bank paid on savings.", example = "120.15")
        BigDecimal interestExpense,

        @Schema(description = "`interestIncome` + `feeIncome` - `interestExpense`.", example = "275.25")
        BigDecimal netIncome
) {
}
