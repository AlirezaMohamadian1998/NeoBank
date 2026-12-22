package com.neobank.neobank.loan.collection;

import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.loan.LoanRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class LoanCollectionJobTest {

    private final LoanRepository loanRepository = mock(LoanRepository.class);

    private final LoanCollectionService loanCollectionService = mock(LoanCollectionService.class);

    private final LoanCollectionJob loanCollectionJob = new LoanCollectionJob(
            loanRepository,
            loanCollectionService,
            mock(JobRunRecorder.class),
            Clock.fixed(Instant.parse("2026-02-15T00:30:00Z"), ZoneOffset.UTC)
    );

    @Test
    void oneFailingLoanDoesNotStopTheOthers() {
        LocalDate today = LocalDate.of(2026, 2, 15);
        given(loanRepository.findIdsWithInstallmentDueBy(today)).willReturn(List.of(1L, 2L));
        willThrow(new IllegalStateException("boom")).given(loanCollectionService).collectDueInstallments(1L, today);

        assertThat(loanCollectionJob.collectDueInstallments()).isEqualTo(1);

        verify(loanCollectionService).collectDueInstallments(1L, today);
        verify(loanCollectionService).collectDueInstallments(2L, today);
    }
}
