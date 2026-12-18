package com.neobank.neobank.application;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;

// An approved Application, with everything its email needs: amount is the Loan's principal, or the credit account's new limit
public record ApplicationApproved(
        String applicationReference,
        String recipientEmail,
        ApplicationKind kind,
        BigDecimal amount,
        CurrencyCode currency
) {
    public static final String TYPE = "ApplicationApproved";

    public static final int VERSION = 1;
}
