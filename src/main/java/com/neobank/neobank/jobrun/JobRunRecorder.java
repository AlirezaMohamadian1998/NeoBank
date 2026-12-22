package com.neobank.neobank.jobrun;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.function.IntSupplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobRunRecorder {

    private final JobRunRepository jobRunRepository;

    private final Clock clock;

    // work returns how many items it had to skip because they failed.
    // Its exception isn't rethrown: one from a startup catch-up would stop the app from starting.
    public void record(ScheduledJob job, IntSupplier work) {
        JobRun run = jobRunRepository.save(JobRun.start(job, Instant.now(clock)));

        try {
            int failedItems = work.getAsInt();
            run.complete(failedItems, Instant.now(clock));
        } catch (RuntimeException e) {
            log.error("Job {} failed", job, e);
            run.fail(e, Instant.now(clock));
        }

        jobRunRepository.save(run);
    }
}
