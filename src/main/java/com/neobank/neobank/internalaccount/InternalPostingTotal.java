package com.neobank.neobank.internalaccount;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;

import java.math.BigDecimal;

public record InternalPostingTotal(CurrencyCode currency, InternalAccountPurpose purpose, EntryDirection direction, BigDecimal total) {
}
