package com.neobank.neobank.audit;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "The kind of record an event acted on:\n"
        + "- `SESSION`: a session; the reference is the session's id from the sessions list.\n"
        + "- `ACCOUNT`: an account; the reference is its 14-digit number.\n"
        + "- `DEBIT_CARD`, `CREDIT_CARD`: a card; the reference is the card's reference.\n"
        + "- `LOAN`: a Loan; the reference is the Loan's reference.")
public enum AuditTargetType {
    SESSION,
    ACCOUNT,
    DEBIT_CARD,
    CREDIT_CARD,
    LOAN
}
