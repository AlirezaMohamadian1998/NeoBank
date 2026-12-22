package com.neobank.neobank.jobrun;

import com.neobank.neobank.jobrun.dto.ScheduledJobResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class JobRunServiceTest {

    private static final ScheduledJob JOB = ScheduledJob.LOAN_COLLECTIONS;

    private final JobRunRepository jobRunRepository = mock(JobRunRepository.class);

    private final MockEnvironment environment = new MockEnvironment();

    @BeforeEach
    void everyJobRunsDailyAtHalfPastMidnight() {
        for (ScheduledJob job : ScheduledJob.values()) {
            environment.setProperty(job.getCronProperty(), "0 30 0 * * *");
        }
    }

    @Test
    void aJobIsOverdueOnceItsNextRunIsMoreThanFifteenMinutesLate() {
        lastRunStartedAt("2026-03-08T00:30:00Z");

        assertThat(jobAt("2026-03-09T00:45:00Z").overdue()).isFalse();
        assertThat(jobAt("2026-03-09T00:45:01Z").overdue()).isTrue();
    }

    @Test
    void aStartupRunDoesNotReplaceTheNextScheduledOne() {
        lastRunStartedAt("2026-03-08T18:00:00Z");

        assertThat(jobAt("2026-03-09T00:00:00Z").overdue()).isFalse();
        assertThat(jobAt("2026-03-09T01:00:00Z").overdue()).isTrue();
    }

    @Test
    void aJobThatHasNeverRunIsNotOverdue() {
        ScheduledJobResponse job = jobAt("2026-03-09T12:00:00Z");

        assertThat(job.overdue()).isFalse();
        assertThat(job.lastRun()).isNull();
        assertThat(job.nextRunAt()).isEqualTo("2026-03-10T00:30:00Z");
    }

    @Test
    void aJobWithItsScheduleTurnedOffHasNoNextRunAndIsNeverOverdue() {
        environment.setProperty(JOB.getCronProperty(), "-");
        lastRunStartedAt("2026-01-01T00:30:00Z");

        ScheduledJobResponse job = jobAt("2026-03-09T12:00:00Z");

        assertThat(job.overdue()).isFalse();
        assertThat(job.nextRunAt()).isNull();
        assertThat(job.lastRun()).isNotNull();
    }

    private void lastRunStartedAt(String startedAt) {
        given(jobRunRepository.findFirstByJobOrderByStartedAtDescIdDesc(JOB))
                .willReturn(Optional.of(JobRun.start(JOB, Instant.parse(startedAt))));
    }

    private ScheduledJobResponse jobAt(String now) {
        JobRunService jobRunService = new JobRunService(jobRunRepository, environment, Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
        return jobRunService.getJobs().stream().filter(job -> job.job() == JOB).findFirst().orElseThrow();
    }
}
