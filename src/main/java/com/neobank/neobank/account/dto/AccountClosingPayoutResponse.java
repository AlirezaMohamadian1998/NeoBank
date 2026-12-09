package com.neobank.neobank.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "The payment of a closed account's balance into its Payout Account.")
public record AccountClosingPayoutResponse(
        @Schema(description = "The payout transaction's reference.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
        String transactionReference,
        @Schema(description = "The amount taken from the closed account, in its currency.", example = "1250.00")
        BigDecimal debitedAmount,
        @Schema(description = "The closed account's currency.")
        CurrencyCode debitedCurrency,
        @Schema(description = "The amount paid into the Payout Account, in its currency.", example = "1150.00")
        BigDecimal creditedAmount,
        @Schema(description = "The Payout Account's currency.")
        CurrencyCode creditedCurrency,
        @Schema(description = "Units of the Payout Account's currency per unit of the closed account's currency. Left out when nothing was converted.", example = "0.92")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal fxRate
) {
}
