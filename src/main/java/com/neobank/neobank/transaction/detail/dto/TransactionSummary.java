package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TransactionSummary(
        String transactionReference,

        TransactionType transactionType,

        TransactionStatus status,

        Instant createdAt,

        String note,

        BigDecimal requestedAmount,

        CurrencyCode requestedCurrency,

        FxRatesResponse fx,

        List<TransactionEntryResponse> entries
) {
}
