package com.neobank.neobank.creditaccount.payoff;

import java.math.BigDecimal;
import java.time.Instant;

public record PayoffQuote(
        String quoteId,
        String accountNumber,
        BigDecimal payoffAmount,
        Instant expiresAt
) {
}
