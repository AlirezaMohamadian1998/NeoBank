package com.neobank.neobank.outbox;

import com.neobank.neobank.jobrun.JobRunRecorder;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class OutboxCleanupJobTest {

    private static final Instant NOW = Instant.parse("2026-03-08T10:00:00Z");

    private static final Duration RETENTION = Duration.ofDays(7);

    private static final Instant CUTOFF = NOW.minus(RETENTION);

    private static final Pageable BATCH = PageRequest.ofSize(OutboxCleanupJob.BATCH_SIZE);

    private final OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);

    private final OutboxCleanupJob outboxCleanupJob = new OutboxCleanupJob(
            outboxEventRepository,
            new OutboxProperties(100, RETENTION),
            mock(JobRunRecorder.class),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void deletesInBatchesUntilABatchComesBackShort() {
        List<UUID> fullBatch = IntStream.range(0, OutboxCleanupJob.BATCH_SIZE).mapToObj(i -> UUID.randomUUID()).toList();
        List<UUID> shortBatch = List.of(UUID.randomUUID(), UUID.randomUUID());

        given(outboxEventRepository.findIdsPublishedBefore(CUTOFF, BATCH)).willReturn(fullBatch, shortBatch);

        outboxCleanupJob.deletePublishedEvents();

        verify(outboxEventRepository, times(2)).findIdsPublishedBefore(CUTOFF, BATCH);
        verify(outboxEventRepository).deleteAllByIdInBatch(fullBatch);
        verify(outboxEventRepository).deleteAllByIdInBatch(shortBatch);
        verifyNoMoreInteractions(outboxEventRepository);
    }
}
