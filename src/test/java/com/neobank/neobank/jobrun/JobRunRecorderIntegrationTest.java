package com.neobank.neobank.jobrun;

import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class JobRunRecorderIntegrationTest {

    @Autowired
    private JobRunRecorder jobRunRecorder;

    @Autowired
    private JobRunRepository jobRunRepository;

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
}
