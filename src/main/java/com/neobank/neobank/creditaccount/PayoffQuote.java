package com.neobank.neobank.creditaccount;

import java.math.BigDecimal;
import java.time.Instant;

public record PayoffQuote(
        String quoteId,
        String accountNumber,
        BigDecimal payoffAmount,
        Instant expiresAt
) {
}
