package com.neobank.neobank.jobrun;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class JobRunTest {

    private static final Instant START = Instant.parse("2026-03-08T00:15:00Z");

    private final JobRun run = JobRun.start(ScheduledJob.CREDIT_STATEMENTS, START);

    @Test
    void anUnfinishedRunIsRunningUntilItCountsAsInterrupted() {
        Instant interruptedAt = START.plus(JobRun.INTERRUPTED_AFTER);

        assertThat(run.getOutcome(interruptedAt.minusMillis(1))).isEqualTo(JobRunOutcome.RUNNING);
        assertThat(run.getOutcome(interruptedAt)).isEqualTo(JobRunOutcome.INTERRUPTED);
    }

    @Test
    void aRunLongerThanTheInterruptedLimitStillSucceedsOnceItFinishes() {
        Instant end = START.plus(JobRun.INTERRUPTED_AFTER).plusSeconds(60);
        run.complete(0, end);

        assertThat(run.getOutcome(end)).isEqualTo(JobRunOutcome.SUCCEEDED);
    }

    @Test
    void aRunWithAFailedItemCompletedWithFailures() {
        run.complete(1, START.plusSeconds(5));

        assertThat(run.getOutcome(START.plusSeconds(5))).isEqualTo(JobRunOutcome.COMPLETED_WITH_FAILURES);
    }

    @Test
    void aLongErrorIsCutToWhatTheColumnHolds() {
        run.fail(new IllegalStateException("x".repeat(1000)), START.plusSeconds(5));

        assertThat(run.getOutcome(START.plusSeconds(5))).isEqualTo(JobRunOutcome.FAILED);
        assertThat(run.getError()).hasSize(JobRun.MAX_ERROR_LENGTH).startsWith("java.lang.IllegalStateException: xxx");
    }
}
