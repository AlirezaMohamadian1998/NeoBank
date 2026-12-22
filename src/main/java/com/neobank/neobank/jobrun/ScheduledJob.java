package com.neobank.neobank.jobrun;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

// The jobs whose runs are recorded. OutboxPublisher isn't one: it runs every 500 ms.
@Schema(enumAsRef = true, description = "A scheduled job:\n"
        + "- `CREDIT_STATEMENTS`: writes Credit Statements and charges Late Fees.\n"
        + "- `PAYMENT_REMINDERS`: sends Payment Reminders.\n"
        + "- `LOAN_COLLECTIONS`: collects due Installments.\n"
        + "- `SAVINGS_INTEREST`: pays Savings Interest.\n"
        + "- `CARD_AUTHORIZATION_EXPIRY`: expires Authorizations that weren't captured in time.\n"
        + "- `RECONCILIATION`: checks every balance and transaction.\n"
        + "- `IDEMPOTENCY_CLEANUP`, `OUTBOX_CLEANUP`, `NOTIFICATION_CLEANUP`, `PROCESSED_NOTIFICATION_EVENT_CLEANUP`, "
        + "`JOB_RUN_CLEANUP`: delete old records.")
@Getter
@RequiredArgsConstructor
public enum ScheduledJob {
    CREDIT_STATEMENTS("credit-statements.cron"),
    PAYMENT_REMINDERS("payment-reminders.cron"),
    LOAN_COLLECTIONS("loan-collections.cron"),
    SAVINGS_INTEREST("savings-interest.cron"),
    CARD_AUTHORIZATION_EXPIRY("card-authorizations.cron"),
    RECONCILIATION("reconciliation.cron"),
    IDEMPOTENCY_CLEANUP("idempotency.cleanup-cron"),
    OUTBOX_CLEANUP("outbox.cleanup-cron"),
    NOTIFICATION_CLEANUP("inbox.cleanup-cron"),
    PROCESSED_NOTIFICATION_EVENT_CLEANUP("notification.cleanup-cron"),
    JOB_RUN_CLEANUP("job-runs.cleanup-cron");

    private final String cronProperty;
}
