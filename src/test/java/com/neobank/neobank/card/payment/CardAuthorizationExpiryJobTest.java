package com.neobank.neobank.card.payment;

import com.neobank.neobank.jobrun.JobRunRecorder;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class CardAuthorizationExpiryJobTest {

    private static final Instant NOW = Instant.parse("2026-03-08T10:00:00Z");

    private final CardAuthorizationRepository cardAuthorizationRepository = mock(CardAuthorizationRepository.class);

    private final CardAuthorizationService cardAuthorizationService = mock(CardAuthorizationService.class);

    private final CardAuthorizationExpiryJob cardAuthorizationExpiryJob = new CardAuthorizationExpiryJob(
            cardAuthorizationRepository,
            cardAuthorizationService,
            mock(JobRunRecorder.class),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void oneFailingAuthorizationDoesNotStopTheOthers() {
        given(cardAuthorizationRepository.findReferencesDueForExpiry(NOW)).willReturn(List.of("a".repeat(32), "b".repeat(32)));
        willThrow(new IllegalStateException("boom")).given(cardAuthorizationService).expire("a".repeat(32), NOW);

        assertThat(cardAuthorizationExpiryJob.expireDueAuthorizations()).isEqualTo(1);

        verify(cardAuthorizationService).expire("a".repeat(32), NOW);
        verify(cardAuthorizationService).expire("b".repeat(32), NOW);
    }

    @Test
    void versionConflictOnTheCardAccountIsRetried() {
        given(cardAuthorizationRepository.findReferencesDueForExpiry(NOW)).willReturn(List.of("a".repeat(32)));
        willThrow(new OptimisticLockingFailureException("conflict"))
                .willDoNothing()
                .given(cardAuthorizationService).expire("a".repeat(32), NOW);

        assertThat(cardAuthorizationExpiryJob.expireDueAuthorizations()).isZero();

        verify(cardAuthorizationService, times(2)).expire("a".repeat(32), NOW);
    }
}
