package com.neobank.neobank.ledger;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;

import java.math.BigDecimal;

// Tells the projection to apply one internal entry to its Internal Account's Projected balance
public record InternalEntryPosted(
        String entryReference,
        String transactionReference,
        String ledgerReference,
        EntryDirection direction,
        BigDecimal amount,
        CurrencyCode currency
) {
    public static final String TYPE = "InternalEntryPosted";

    public static final int VERSION = 1;
}
