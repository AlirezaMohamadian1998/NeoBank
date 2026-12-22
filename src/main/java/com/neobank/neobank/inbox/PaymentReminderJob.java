package com.neobank.neobank.inbox;

import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.creditaccount.statement.StatementPaymentReminder;
import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.jobrun.ScheduledJob;
import com.neobank.neobank.loan.InstallmentDueSoon;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentRepository;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentReminderJob {

    private static final int REMINDER_WINDOW_DAYS = 3;

    private final CreditStatementRepository creditStatementRepository;

    private final LoanInstallmentRepository loanInstallmentRepository;

    private final OutboxService outboxService;

    private final TransactionTemplate transactionTemplate;

    private final JobRunRecorder jobRunRecorder;

    private final Clock clock;

    @Scheduled(cron = "${payment-reminders.cron}", zone = "UTC")
    @SchedulerLock(name = "payment-reminders")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.PAYMENT_REMINDERS, this::sendPaymentReminders);
    }

    public int sendPaymentReminders() {
        LocalDate today = LocalDate.now(clock);

        return recordStatementReminders(today) + recordInstallmentReminders(today);
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }

    private int recordStatementReminders(LocalDate today) {
        LocalDate windowEnd = today.plusDays(REMINDER_WINDOW_DAYS);
        int failedItems = 0;

        for(CreditStatement statement : creditStatementRepository.findUnclosedPositiveDueBetween(today, windowEnd)) {
            String statementReference = statement.getStatementReference();
            try {
                transactionTemplate.executeWithoutResult(status -> outboxService.record(
                        AggregateType.CREDIT_ACCOUNT,
                        statement.getCreditAccount().getAccountNumber(),
                        StatementPaymentReminder.TYPE,
                        StatementPaymentReminder.VERSION,
                        new StatementPaymentReminder(statementReference)
                ));
            } catch(RuntimeException e) {
                log.error("Recording the payment reminder failed for Credit Statement {}", statementReference, e);
                failedItems++;
            }
        }

        return failedItems;
    }

    private int recordInstallmentReminders(LocalDate today) {
        LocalDate windowStart = today.plusDays(1);
        LocalDate windowEnd = today.plusDays(REMINDER_WINDOW_DAYS);
        int failedItems = 0;

        for(LoanInstallment installment : loanInstallmentRepository.findUnpaidDueBetween(windowStart, windowEnd)) {
            String loanReference = installment.getLoan().getLoanReference();
            try {
                transactionTemplate.executeWithoutResult(status -> outboxService.record(
                        AggregateType.LOAN,
                        loanReference,
                        InstallmentDueSoon.TYPE,
                        InstallmentDueSoon.VERSION,
                        new InstallmentDueSoon(loanReference, installment.getDueDate())
                ));
            } catch(RuntimeException e) {
                log.error("Recording the payment reminder failed for the Installment of loan {} due on {}",
                        loanReference, installment.getDueDate(), e);
                failedItems++;
            }
        }

        return failedItems;
    }
}
