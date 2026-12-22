package com.neobank.neobank.jobrun;

import com.neobank.neobank.admin.AdminProperties;
import com.neobank.neobank.admin.AdminProperties.ConfiguredAdmin;
import com.neobank.neobank.mail.MailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.IntSupplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobRunRecorder {

    // Keeps a job that runs every 10 minutes from sending a mail each time
    private static final Duration QUIET_PERIOD = Duration.ofHours(12);

    private final JobRunRepository jobRunRepository;

    private final AdminProperties adminProperties;

    private final MailService mailService;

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

        if (run.getOutcome(run.getFinishedAt()) != JobRunOutcome.SUCCEEDED
                && !jobRunRepository.hasFailedRunBefore(job, run.getId(), run.getStartedAt().minus(QUIET_PERIOD))) {
            emailAdmins(run);
        }
    }

    // Sent directly, not through the outbox, so it still goes out while Kafka is down
    private void emailAdmins(JobRun run) {
        for (ConfiguredAdmin admin : adminProperties.admins()) {
            try {
                mailService.sendJobRunFailed(admin.email(), run.getJob(), run.getStartedAt(), run.getFailedItems());
            } catch (RuntimeException e) {
                log.error("Could not email an Admin about the failed run of job {}", run.getJob(), e);
            }
        }
    }
}
