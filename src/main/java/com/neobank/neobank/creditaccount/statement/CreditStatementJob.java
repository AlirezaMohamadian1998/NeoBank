package com.neobank.neobank.creditaccount.statement;

import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.jobrun.ScheduledJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;

@Slf4j
@Component
@RequiredArgsConstructor
public class CreditStatementJob {

    private final CreditAccountRepository creditAccountRepository;

    private final CreditStatementService creditStatementService;

    private final JobRunRecorder jobRunRecorder;

    private final Clock clock;

    private final RetryTemplate retryTemplate = new RetryTemplate(RetryPolicy.builder()
            .maxRetries(4)
            .delay(Duration.ofMillis(200))
            .multiplier(2)
            .maxDelay(Duration.ofSeconds(4))
            .jitter(Duration.ofMillis(50))
            .includes(ConcurrencyFailureException.class)
            .build());

    @Scheduled(cron = "${credit-statements.cron}", zone = "UTC")
    @SchedulerLock(name = "credit-statements")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.CREDIT_STATEMENTS, this::generateDueStatementsAndChargeLateFees);
    }

    public int generateDueStatementsAndChargeLateFees() {
        LocalDate today = LocalDate.now(clock);
        int failedItems = 0;

        for(Long creditAccountId : creditAccountRepository.findIdsWithStatementOrLateFeeDue(today)) {
            try {
                retryTemplate.invoke(() -> creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccountId, today));
            } catch(RuntimeException e) {
                log.error("Closing cycles and charging late fees failed for credit account {}", creditAccountId, e);
                failedItems++;
            }
        }

        return failedItems;
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }
}
