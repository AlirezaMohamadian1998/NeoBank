package com.neobank.neobank.savings;

import com.neobank.neobank.jobrun.JobRunRecorder;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class SavingsInterestJobTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 2, 15);

    private final InterestPeriodRepository interestPeriodRepository = mock(InterestPeriodRepository.class);

    private final SavingsInterestService savingsInterestService = mock(SavingsInterestService.class);

    private final SavingsInterestJob savingsInterestJob = new SavingsInterestJob(
            interestPeriodRepository,
            savingsInterestService,
            mock(JobRunRecorder.class),
            Clock.fixed(Instant.parse("2027-02-15T01:00:00Z"), ZoneOffset.UTC)
    );

    @Test
    void oneFailingAccountDoesNotStopTheOthers() {
        given(interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(LocalDate.of(2027, 1, 15))).willReturn(List.of(1L, 2L));
        willThrow(new IllegalStateException("boom")).given(savingsInterestService).payDueInterest(1L, TODAY);

        assertThat(savingsInterestJob.payDueInterest()).isEqualTo(1);

        verify(savingsInterestService).payDueInterest(1L, TODAY);
        verify(savingsInterestService).payDueInterest(2L, TODAY);
    }

    @Test
    void versionConflictOnAnAccountIsRetried() {
        given(interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(LocalDate.of(2027, 1, 15))).willReturn(List.of(1L));
        willThrow(new OptimisticLockingFailureException("conflict"))
                .willDoNothing()
                .given(savingsInterestService).payDueInterest(1L, TODAY);

        assertThat(savingsInterestJob.payDueInterest()).isZero();

        verify(savingsInterestService, times(2)).payDueInterest(1L, TODAY);
    }
}
