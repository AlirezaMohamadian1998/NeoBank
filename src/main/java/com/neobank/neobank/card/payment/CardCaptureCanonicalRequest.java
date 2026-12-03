package com.neobank.neobank.card.payment;

import com.neobank.neobank.transaction.TransactionType;

import java.math.BigDecimal;

public record CardCaptureCanonicalRequest(
        TransactionType transactionType,
        String merchantAccountNumber,
        String authorizationReference,
        BigDecimal amount
) {
}
