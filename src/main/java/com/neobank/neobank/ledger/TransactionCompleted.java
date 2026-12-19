package com.neobank.neobank.ledger;

// Recorded whenever a BankTransaction completes, so downstream consumers like the inbox can react to it
public record TransactionCompleted(String transactionReference) {

    public static final String TYPE = "TransactionCompleted";

    public static final int VERSION = 1;
}
