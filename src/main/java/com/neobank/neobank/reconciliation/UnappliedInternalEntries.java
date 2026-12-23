package com.neobank.neobank.reconciliation;

import java.time.Instant;

// One Internal Account's entries that never reached its Projected balance
public record UnappliedInternalEntries(String ledgerReference, long entries, Instant oldestCreatedAt) {
}
