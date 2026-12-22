package com.neobank.neobank.jobrun;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.LongStream;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class JobRunCleanupJobTest {

    private static final Instant NOW = Instant.parse("2026-06-08T03:00:00Z");

    private static final Duration RETENTION = Duration.ofDays(90);

    private static final Instant CUTOFF = NOW.minus(RETENTION);

    private static final Pageable BATCH = PageRequest.ofSize(JobRunCleanupJob.BATCH_SIZE);

    private final JobRunRepository jobRunRepository = mock(JobRunRepository.class);

    private final JobRunCleanupJob jobRunCleanupJob = new JobRunCleanupJob(
            jobRunRepository,
            new JobRunProperties(RETENTION),
            mock(JobRunRecorder.class),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void deletesInBatchesUntilABatchComesBackShort() {
        List<Long> fullBatch = LongStream.rangeClosed(1, JobRunCleanupJob.BATCH_SIZE).boxed().toList();
        List<Long> shortBatch = List.of(1001L, 1002L);

        given(jobRunRepository.findIdsStartedBefore(CUTOFF, BATCH)).willReturn(fullBatch, shortBatch);

        jobRunCleanupJob.deleteExpiredRuns();

        verify(jobRunRepository, times(2)).findIdsStartedBefore(CUTOFF, BATCH);
        verify(jobRunRepository).deleteAllByIdInBatch(fullBatch);
        verify(jobRunRepository).deleteAllByIdInBatch(shortBatch);
        verifyNoMoreInteractions(jobRunRepository);
    }
}
