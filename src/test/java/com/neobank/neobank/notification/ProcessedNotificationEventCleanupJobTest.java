package com.neobank.neobank.notification;

import com.neobank.neobank.jobrun.JobRunRecorder;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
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

class ProcessedNotificationEventCleanupJobTest {

    private static final Instant NOW = Instant.parse("2026-03-08T10:00:00Z");

    private static final Instant CUTOFF = NOW.minus(ProcessedNotificationEventCleanupJob.RETENTION);

    private static final Pageable BATCH = PageRequest.ofSize(ProcessedNotificationEventCleanupJob.BATCH_SIZE);

    private final ProcessedNotificationEventRepository repository = mock(ProcessedNotificationEventRepository.class);

    private final ProcessedNotificationEventCleanupJob cleanupJob =
            new ProcessedNotificationEventCleanupJob(repository, mock(JobRunRecorder.class), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void deletesInBatchesUntilABatchComesBackShort() {
        List<UUID> fullBatch = IntStream.range(0, ProcessedNotificationEventCleanupJob.BATCH_SIZE).mapToObj(i -> UUID.randomUUID()).toList();
        List<UUID> shortBatch = List.of(UUID.randomUUID(), UUID.randomUUID());

        given(repository.findIdsProcessedBefore(CUTOFF, BATCH)).willReturn(fullBatch, shortBatch);

        cleanupJob.deleteExpiredEvents();

        verify(repository, times(2)).findIdsProcessedBefore(CUTOFF, BATCH);
        verify(repository).deleteAllByIdInBatch(fullBatch);
        verify(repository).deleteAllByIdInBatch(shortBatch);
        verifyNoMoreInteractions(repository);
    }
}
