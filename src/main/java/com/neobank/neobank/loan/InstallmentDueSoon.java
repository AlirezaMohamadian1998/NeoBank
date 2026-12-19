package com.neobank.neobank.loan;

import java.time.LocalDate;

// A Payment Reminder trigger for a Loan Installment; InboxConsumer reloads live state at consumption time
public record InstallmentDueSoon(String loanReference, LocalDate dueDate) {
    public static final String TYPE = "InstallmentDueSoon";

    public static final int VERSION = 1;
}
