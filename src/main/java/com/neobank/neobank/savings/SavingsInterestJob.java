package com.neobank.neobank.savings;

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
public class SavingsInterestJob {

    private final InterestPeriodRepository interestPeriodRepository;

    private final SavingsInterestService savingsInterestService;

    private final Clock clock;

    private final RetryTemplate retryTemplate = new RetryTemplate(RetryPolicy.builder()
            .maxRetries(4)
            .delay(Duration.ofMillis(200))
            .multiplier(2)
            .maxDelay(Duration.ofSeconds(4))
            .jitter(Duration.ofMillis(50))
            .includes(ConcurrencyFailureException.class)
            .build());

    @Scheduled(cron = "${savings-interest.cron:0 0 1 * * *}", zone = "UTC")
    @SchedulerLock(name = "savings-interest")
    public void payDueInterest() {
        LocalDate today = LocalDate.now(clock);

        for(Long accountId : interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(today.minusMonths(1))) {
            try {
                retryTemplate.invoke(() -> savingsInterestService.payDueInterest(accountId, today));
            } catch(RuntimeException e) {
                log.error("Paying savings interest failed for account {}", accountId, e);
            }
        }
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        payDueInterest();
    }
}
