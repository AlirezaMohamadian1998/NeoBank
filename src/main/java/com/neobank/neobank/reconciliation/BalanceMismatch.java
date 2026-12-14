package com.neobank.neobank.reconciliation;

import java.math.BigDecimal;

public interface BalanceMismatch {

    String getLedgerReference();

    BigDecimal getStoredBalance();

    BigDecimal getAppliedEntriesTotal();
}
