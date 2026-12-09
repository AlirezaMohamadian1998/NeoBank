package com.neobank.neobank.transaction.detail.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "The rates a converted transaction used, each from the transaction's currency: the requested amount times a rate gives that side's amount.")
public record FxRatesResponse(
        @Schema(description = "The currency of the account money left.")
        CurrencyCode sourceCurrency,

        @Schema(description = "The rate to the source currency.", example = "0.92150000")
        BigDecimal sourceRate,

        @Schema(description = "The currency of the account money went to.")
        CurrencyCode destinationCurrency,

        @Schema(description = "The rate to the destination currency.", example = "1")
        BigDecimal destinationRate
) {
}
