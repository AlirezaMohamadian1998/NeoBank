package com.neobank.neobank.notification;

import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.jobrun.ScheduledJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProcessedNotificationEventCleanupJob {

    static final int BATCH_SIZE = 1000;

    // A Dead Letter can be retried for 14 days or a bit longer, because Kafka deletes in whole segments.
    // The ids must outlive it, or a retry could send a mail twice.
    static final Duration RETENTION = Duration.ofDays(30);

    private final ProcessedNotificationEventRepository processedNotificationEventRepository;

    private final JobRunRecorder jobRunRecorder;

    private final Clock clock;

    @Scheduled(cron = "${notification.cleanup-cron}", zone = "UTC")
    @SchedulerLock(name = "processed-notification-event-cleanup")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.PROCESSED_NOTIFICATION_EVENT_CLEANUP, () -> {
            deleteExpiredEvents();
            return 0;
        });
    }

    public void deleteExpiredEvents() {
        Instant cutoff = Instant.now(clock).minus(RETENTION);
        Pageable batch = PageRequest.ofSize(BATCH_SIZE);
        int totalDeleted = 0;

        List<UUID> ids;
        do {
            ids = processedNotificationEventRepository.findIdsProcessedBefore(cutoff, batch);
            if (!ids.isEmpty()) {
                processedNotificationEventRepository.deleteAllByIdInBatch(ids);
                totalDeleted += ids.size();
            }
        } while (ids.size() == BATCH_SIZE);

        if (totalDeleted > 0) {
            log.info("Deleted {} processed notification events older than {}", totalDeleted, cutoff);
        }
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }
}
