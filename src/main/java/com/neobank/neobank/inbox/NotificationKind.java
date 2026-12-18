package com.neobank.neobank.inbox;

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
