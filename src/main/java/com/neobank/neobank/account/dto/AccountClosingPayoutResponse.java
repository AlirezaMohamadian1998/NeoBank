package com.neobank.neobank.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;

public record AccountClosingPayoutResponse(
        String transactionReference,
        BigDecimal debitedAmount,
        CurrencyCode debitedCurrency,
        BigDecimal creditedAmount,
        CurrencyCode creditedCurrency,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal fxRate
) {
}
