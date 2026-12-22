package com.neobank.neobank.jobrun;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// The jobs whose runs are recorded. OutboxPublisher isn't one: it runs every 500 ms.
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
