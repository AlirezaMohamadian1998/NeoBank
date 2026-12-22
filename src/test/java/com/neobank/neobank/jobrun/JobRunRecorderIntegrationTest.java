package com.neobank.neobank.jobrun;

import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class JobRunRecorderIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@neobank.test";

    @Autowired
    private JobRunRecorder jobRunRecorder;

    @Autowired
    private JobRunRepository jobRunRepository;

    @Autowired
    private JobRunCleanupJob jobRunCleanupJob;

    @Autowired
    private JobRunProperties jobRunProperties;

    @Autowired
    private MailpitClient mailpit;

    @BeforeEach
    void setUp() {
        jobRunRepository.deleteAll();
    }

    @Test
    void theRunIsStoredBeforeTheWorkStartsAndFinishedAfterIt() {
        jobRunRecorder.record(ScheduledJob.LOAN_COLLECTIONS, () -> {
            assertThat(jobRunRepository.findAll()).singleElement()
                    .satisfies(run -> assertThat(run.getOutcome(Instant.now())).isEqualTo(JobRunOutcome.RUNNING));
            return 2;
        });

        assertThat(jobRunRepository.findAll()).singleElement().satisfies(run -> {
            assertThat(run.getJob()).isEqualTo(ScheduledJob.LOAN_COLLECTIONS);
            assertThat(run.getFinishedAt()).isNotNull();
            assertThat(run.getFailedItems()).isEqualTo(2);
            assertThat(run.getError()).isNull();
        });
    }

    @Test
    void anExceptionIsStoredAndNotRethrown() {
        jobRunRecorder.record(ScheduledJob.RECONCILIATION, () -> {
            throw new IllegalStateException("boom");
        });

        assertThat(jobRunRepository.findAll()).singleElement().satisfies(run -> {
            assertThat(run.getOutcome(Instant.now())).isEqualTo(JobRunOutcome.FAILED);
            assertThat(run.getError()).isEqualTo("java.lang.IllegalStateException: boom");
            assertThat(run.getFailedItems()).isNull();
        });
    }

    @Test
    void cleanupDeletesRunsPastTheRetentionAndRecordsItsOwnRun() {
        Instant cutoff = Instant.now().minus(jobRunProperties.retention());
        jobRunRepository.save(JobRun.start(ScheduledJob.RECONCILIATION, cutoff.minusSeconds(60)));
        jobRunRepository.save(JobRun.start(ScheduledJob.LOAN_COLLECTIONS, cutoff.plusSeconds(60)));

        jobRunCleanupJob.runScheduled();

        assertThat(jobRunRepository.findAll()).extracting(JobRun::getJob)
                .containsExactlyInAnyOrder(ScheduledJob.LOAN_COLLECTIONS, ScheduledJob.JOB_RUN_CLEANUP);
    }

    @Test
    void adminsAreToldHowManyItemsFailed() {
        jobRunRecorder.record(ScheduledJob.SAVINGS_INTEREST, () -> 3);

        assertThat(mailpit.latestText(ADMIN_EMAIL))
                .contains("\"savings interest\"", "finished, but 3 of its items failed");
    }

    @Test
    void adminsAreToldThatAnErrorStoppedTheRunWithoutTheErrorItself() {
        jobRunRecorder.record(ScheduledJob.CREDIT_STATEMENTS, () -> {
            throw new IllegalStateException("secret detail");
        });

        assertThat(mailpit.latestText(ADMIN_EMAIL))
                .contains("\"credit statements\"", "was stopped by an error")
                .doesNotContain("secret detail");
    }

    @Test
    void aJobThatKeepsFailingSendsOneMail() {
        long before = failureMails("card authorization expiry");

        jobRunRecorder.record(ScheduledJob.CARD_AUTHORIZATION_EXPIRY, () -> 1);
        jobRunRecorder.record(ScheduledJob.CARD_AUTHORIZATION_EXPIRY, () -> 0);
        jobRunRecorder.record(ScheduledJob.CARD_AUTHORIZATION_EXPIRY, () -> 1);

        assertThat(failureMails("card authorization expiry")).isEqualTo(before + 1);
    }

    @Test
    void aFailureMoreThanTwelveHoursAgoOrOfAnotherJobDoesNotKeepTheMailBack() {
        long before = failureMails("outbox cleanup");
        saveFailedRun(ScheduledJob.OUTBOX_CLEANUP, Instant.now().minus(Duration.ofHours(12)).minusSeconds(60));
        saveFailedRun(ScheduledJob.IDEMPOTENCY_CLEANUP, Instant.now().minusSeconds(60));

        jobRunRecorder.record(ScheduledJob.OUTBOX_CLEANUP, () -> 1);

        assertThat(failureMails("outbox cleanup")).isEqualTo(before + 1);
    }

    private void saveFailedRun(ScheduledJob job, Instant startedAt) {
        JobRun run = JobRun.start(job, startedAt);
        run.fail(new IllegalStateException("boom"), startedAt.plusSeconds(1));
        jobRunRepository.save(run);
    }

    private long failureMails(String jobName) {
        return mailpit.subjectsSentTo(ADMIN_EMAIL).stream()
                .filter(("Scheduled job failed: " + jobName)::equals)
                .count();
    }
}
