package com.neobank.neobank.transaction.detail.dto;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;

import java.math.BigDecimal;

public record TransactionEntryResponse(
        String entryReference,

        String accountNumber,

        EntryDirection direction,

        BigDecimal amount,

        CurrencyCode currency,

        BigDecimal balanceAfter
) {
}
