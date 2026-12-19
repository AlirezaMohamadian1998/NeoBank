package com.neobank.neobank.creditaccount.statement;

// A Payment Reminder trigger for a Credit Statement; InboxConsumer reloads live state at consumption time
public record StatementPaymentReminder(String statementReference) {
    public static final String TYPE = "StatementPaymentReminder";

    public static final int VERSION = 1;
}
