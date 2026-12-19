package com.neobank.neobank.creditaccount.statement;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.LocalDate;

// A cycle Credit Statement ready for the customer, carrying everything the inbox notification needs
public record StatementIssued(
        String statementReference,
        Long customerId,
        BigDecimal closingBalance,
        BigDecimal minimumPayment,
        LocalDate dueDate,
        CurrencyCode currency
) {
    public static final String TYPE = "StatementIssued";

    public static final int VERSION = 1;
}
