package com.neobank.neobank.transaction.history;

import com.neobank.neobank.transaction.EntryDirection;

public record TransferParty(Long transactionId, EntryDirection direction, String fullName) {
}
