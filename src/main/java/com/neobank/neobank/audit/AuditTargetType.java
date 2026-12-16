package com.neobank.neobank.audit;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "The kind of record an event acted on:\n"
        + "- `SESSION`: a session; the reference is the session's id from the sessions list.\n"
        + "- `CUSTOMER`: a customer; the reference is the customer's reference.\n"
        + "- `ACCOUNT`: an account; the reference is its 14-digit number.\n"
        + "- `DEBIT_CARD`, `CREDIT_CARD`: a card; the reference is the card's reference.\n"
        + "- `LOAN`: a Loan; the reference is the Loan's reference.\n"
        + "- `CREDIT_STATEMENT`, `LOAN_INSTALLMENT`, `TRANSACTION`: listed by an Admin, without a reference.")
public enum AuditTargetType {
    SESSION,
    CUSTOMER,
    ACCOUNT,
    DEBIT_CARD,
    CREDIT_CARD,
    CREDIT_STATEMENT,
    LOAN,
    LOAN_INSTALLMENT,
    TRANSACTION
}
