package com.neobank.neobank.card.payment;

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
import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class CardAuthorizationExpiryJob {

    private final CardAuthorizationRepository cardAuthorizationRepository;

    private final CardAuthorizationService cardAuthorizationService;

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

    @Scheduled(cron = "${card-authorizations.cron}", zone = "UTC")
    @SchedulerLock(name = "card-authorization-expiry")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.CARD_AUTHORIZATION_EXPIRY, this::expireDueAuthorizations);
    }

    public int expireDueAuthorizations() {
        Instant now = Instant.now(clock);
        int failedItems = 0;

        for(String reference : cardAuthorizationRepository.findReferencesDueForExpiry(now)) {
            try {
                retryTemplate.invoke(() -> cardAuthorizationService.expire(reference, now));
            } catch(RuntimeException e) {
                log.error("Expiring card authorization {} failed", reference, e);
                failedItems++;
            }
        }

        return failedItems;
    }

    // the startup run catches up holds that expired while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }
}
