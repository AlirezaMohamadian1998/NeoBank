package com.neobank.neobank.inbox;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "What kind of Notification it is:\n"
        + "- `TRANSACTION`: a completed money movement touching one of the customer's accounts.\n"
        + "- `CARD_AUTHORIZATION`: a card payment authorized on one of the customer's cards.\n"
        + "- `CARD_AUTHORIZATION_REVERSED`: a held card Authorization that was released or expired.\n"
        + "- `STATEMENT_ISSUED`: a cycle Credit Statement is ready.\n"
        + "- `STATEMENT_DUE_SOON`: Payment Reminder a few days before a Credit Statement's Due Date.\n"
        + "- `STATEMENT_DUE_TODAY`: Payment Reminder on a Credit Statement's Due Date.\n"
        + "- `INSTALLMENT_DUE_SOON`: Payment Reminder a few days before a Loan Installment's Due Date.\n"
        + "- `COLLECTION_FAILED`: a Failed Collection of a due Loan Installment.")
public enum NotificationKind {
    TRANSACTION,
    CARD_AUTHORIZATION,
    CARD_AUTHORIZATION_REVERSED,
    STATEMENT_ISSUED,
    STATEMENT_DUE_SOON,
    STATEMENT_DUE_TODAY,
    INSTALLMENT_DUE_SOON,
    COLLECTION_FAILED;

    public boolean requiresDueDate() {
        return switch (this) {
            case STATEMENT_DUE_SOON, STATEMENT_DUE_TODAY, INSTALLMENT_DUE_SOON, COLLECTION_FAILED -> true;
            case TRANSACTION, CARD_AUTHORIZATION, CARD_AUTHORIZATION_REVERSED, STATEMENT_ISSUED -> false;
        };
    }
}
