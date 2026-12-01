package com.neobank.neobank.loan.payoff.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;

public record LoanPayoffQuoteResponse(
        String quoteId,
        String loanReference,
        CurrencyCode currency,
        BigDecimal overdueAmount,
        BigDecimal lateFees,
        BigDecimal penaltyInterest,
        BigDecimal currentInstallmentAmount,
        BigDecimal remainingPrincipalAfterInstallments,
        BigDecimal payoffAmount,
        Instant expiresAt
) {
}
