package com.neobank.neobank.inbox;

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

class NotificationCleanupJobTest {

    private static final Instant NOW = Instant.parse("2026-06-08T02:30:00Z");

    private static final Duration RETENTION = Duration.ofDays(90);

    private static final Instant CUTOFF = NOW.minus(RETENTION);

    private static final Pageable BATCH = PageRequest.ofSize(NotificationCleanupJob.BATCH_SIZE);

    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);

    private final NotificationCleanupJob notificationCleanupJob = new NotificationCleanupJob(
            notificationRepository,
            new InboxProperties(RETENTION),
            mock(JobRunRecorder.class),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void deletesInBatchesUntilABatchComesBackShort() {
        List<Long> fullBatch = LongStream.rangeClosed(1, NotificationCleanupJob.BATCH_SIZE).boxed().toList();
        List<Long> shortBatch = List.of(1001L, 1002L);

        given(notificationRepository.findIdsCreatedBefore(CUTOFF, BATCH)).willReturn(fullBatch, shortBatch);

        notificationCleanupJob.deleteExpiredNotifications();

        verify(notificationRepository, times(2)).findIdsCreatedBefore(CUTOFF, BATCH);
        verify(notificationRepository).deleteAllByIdInBatch(fullBatch);
        verify(notificationRepository).deleteAllByIdInBatch(shortBatch);
        verifyNoMoreInteractions(notificationRepository);
    }
}
