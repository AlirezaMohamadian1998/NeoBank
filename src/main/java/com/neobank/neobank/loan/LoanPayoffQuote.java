package com.neobank.neobank.loan;

import java.math.BigDecimal;
import java.time.Instant;

public record LoanPayoffQuote(
        String quoteId,
        String loanReference,
        BigDecimal payoffAmount,
        Long ledgerVersion,
        Instant expiresAt
) {
}
