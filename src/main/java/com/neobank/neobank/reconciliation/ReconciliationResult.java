package com.neobank.neobank.reconciliation;

import java.util.List;

public record ReconciliationResult(
        List<BalanceMismatch> balanceMismatches,
        List<UnbalancedTransaction> unbalancedTransactions,
        List<UnappliedInternalEntries> unappliedInternalEntries
) {}
