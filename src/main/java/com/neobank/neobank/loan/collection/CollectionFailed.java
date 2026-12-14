package com.neobank.neobank.loan.collection;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.LocalDate;

// A Failed Collection of one Installment, with everything its email needs
public record CollectionFailed(
        String loanReference,
        String recipientEmail,
        LocalDate dueDate,
        CollectionFailureReason reason,
        BigDecimal amountNeeded,
        CurrencyCode currency,
        String repaymentAccountName,
        String repaymentAccountLastFour
) {
    public static final String TYPE = "CollectionFailed";

    public static final int VERSION = 1;
}
