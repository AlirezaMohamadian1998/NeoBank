package com.neobank.neobank.transaction.detail.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;

public record FxRatesResponse(
        CurrencyCode sourceCurrency,

        BigDecimal sourceRate,

        CurrencyCode destinationCurrency,

        BigDecimal destinationRate
) {
}
