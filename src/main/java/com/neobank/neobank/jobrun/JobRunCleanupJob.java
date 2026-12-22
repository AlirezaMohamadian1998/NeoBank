package com.neobank.neobank.jobrun;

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

@Slf4j
@Component
@RequiredArgsConstructor
public class JobRunCleanupJob {

    static final int BATCH_SIZE = 1000;

    private final JobRunRepository jobRunRepository;

    private final JobRunProperties jobRunProperties;

    private final JobRunRecorder jobRunRecorder;

    private final Clock clock;

    @Scheduled(cron = "${job-runs.cleanup-cron}", zone = "UTC")
    @SchedulerLock(name = "job-run-cleanup")
    public void runScheduled() {
        jobRunRecorder.record(ScheduledJob.JOB_RUN_CLEANUP, () -> {
            deleteExpiredRuns();
            return 0;
        });
    }

    public void deleteExpiredRuns() {
        Instant cutoff = Instant.now(clock).minus(jobRunProperties.retention());
        Pageable batch = PageRequest.ofSize(BATCH_SIZE);
        int totalDeleted = 0;

        List<Long> ids;
        do {
            ids = jobRunRepository.findIdsStartedBefore(cutoff, batch);
            if(!ids.isEmpty()) {
                jobRunRepository.deleteAllByIdInBatch(ids);
                totalDeleted += ids.size();
            }
        } while(ids.size() == BATCH_SIZE);

        if(totalDeleted > 0) {
            log.info("Deleted {} job runs started before {}", totalDeleted, cutoff);
        }
    }

    // the startup run catches up a night missed while the app was down; the self-call skips the lock, so every instance catches up
    @EventListener(value = ApplicationReadyEvent.class, condition = "@environment.getProperty('scheduling.enabled', 'true') == 'true'")
    public void catchUpOnStartup() {
        runScheduled();
    }
}
