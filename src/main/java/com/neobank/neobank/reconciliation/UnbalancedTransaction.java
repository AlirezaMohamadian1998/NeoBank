package com.neobank.neobank.reconciliation;

import java.math.BigDecimal;

public interface UnbalancedTransaction {

    String getReference();

    String getCurrency();

    // debits minus credits
    BigDecimal getDifference();
}
