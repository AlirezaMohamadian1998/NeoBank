package com.neobank.neobank.idempotency;

import com.neobank.neobank.jobrun.JobRunRecorder;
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

class IdempotencyCleanupJobTest {

    private static final Instant NOW = Instant.parse("2026-03-08T10:00:00Z");

    private static final Duration RETENTION = Duration.ofHours(24);

    private static final Instant CUTOFF = NOW.minus(RETENTION);

    private static final Pageable BATCH = PageRequest.ofSize(IdempotencyCleanupJob.BATCH_SIZE);

    private final IdempotencyRecordRepository idempotencyRecordRepository = mock(IdempotencyRecordRepository.class);

    private final IdempotencyCleanupJob idempotencyCleanupJob = new IdempotencyCleanupJob(
            idempotencyRecordRepository,
            new IdempotencyProperties(RETENTION),
            mock(JobRunRecorder.class),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void deletesInBatchesUntilABatchComesBackShort() {
        List<Long> firstBatch = LongStream.rangeClosed(1, IdempotencyCleanupJob.BATCH_SIZE).boxed().toList();
        List<Long> secondBatch = LongStream.rangeClosed(1001, 2000).boxed().toList();
        List<Long> finalBatch = List.of(2001L, 2002L, 2003L);

        given(idempotencyRecordRepository.findIdsOlderThan(CUTOFF, BATCH))
                .willReturn(firstBatch, secondBatch, finalBatch);

        idempotencyCleanupJob.deleteExpiredRecords();

        verify(idempotencyRecordRepository, times(3)).findIdsOlderThan(CUTOFF, BATCH);
        verify(idempotencyRecordRepository).deleteAllByIdInBatch(firstBatch);
        verify(idempotencyRecordRepository).deleteAllByIdInBatch(secondBatch);
        verify(idempotencyRecordRepository).deleteAllByIdInBatch(finalBatch);
        verifyNoMoreInteractions(idempotencyRecordRepository);
    }

    @Test
    void cutoffIsNowMinusTheRetention() {
        Duration customRetention = Duration.ofHours(48);
        IdempotencyCleanupJob job = new IdempotencyCleanupJob(
                idempotencyRecordRepository,
                new IdempotencyProperties(customRetention),
                mock(JobRunRecorder.class),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        Instant expectedCutoff = NOW.minus(customRetention);
        given(idempotencyRecordRepository.findIdsOlderThan(expectedCutoff, BATCH))
                .willReturn(List.of());

        job.deleteExpiredRecords();

        verify(idempotencyRecordRepository).findIdsOlderThan(expectedCutoff, BATCH);
        verifyNoMoreInteractions(idempotencyRecordRepository);
    }
}
