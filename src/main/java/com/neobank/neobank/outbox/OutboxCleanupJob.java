package com.neobank.neobank.outbox;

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
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxCleanupJob {

    static final int BATCH_SIZE = 1000;

    private final OutboxEventRepository outboxEventRepository;

    private final OutboxProperties outboxProperties;

    private final JobRunRecorder jobRunRecorder;

    private final Clock clock;

    @Scheduled(cron = "${outbox.cleanup-cron}", zone = "UTC")
    @SchedulerLock(name = "outbox-cleanup")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.OUTBOX_CLEANUP, () -> {
            deletePublishedEvents();
            return 0;
        });
    }

    public void deletePublishedEvents() {
        Instant cutoff = Instant.now(clock).minus(outboxProperties.retention());
        Pageable batch = PageRequest.ofSize(BATCH_SIZE);
        int totalDeleted = 0;

        List<UUID> ids;
        do {
            ids = outboxEventRepository.findIdsPublishedBefore(cutoff, batch);
            if (!ids.isEmpty()) {
                outboxEventRepository.deleteAllByIdInBatch(ids);
                totalDeleted += ids.size();
            }
        } while (ids.size() == BATCH_SIZE);

        if (totalDeleted > 0) {
            log.info("Deleted {} outbox events published before {}", totalDeleted, cutoff);
        }
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }
}
