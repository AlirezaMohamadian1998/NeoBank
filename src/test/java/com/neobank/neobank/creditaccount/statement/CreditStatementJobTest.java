package com.neobank.neobank.creditaccount.statement;

import com.neobank.neobank.creditaccount.CreditAccountRepository;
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

class CreditStatementJobTest {

    private final CreditAccountRepository creditAccountRepository = mock(CreditAccountRepository.class);

    private final CreditStatementService creditStatementService = mock(CreditStatementService.class);

    private final CreditStatementJob creditStatementJob = new CreditStatementJob(
            creditAccountRepository,
            creditStatementService,
            mock(JobRunRecorder.class),
            Clock.fixed(Instant.parse("2026-02-15T00:15:00Z"), ZoneOffset.UTC)
    );

    @Test
    void oneFailingAccountDoesNotStopTheOthers() {
        LocalDate today = LocalDate.of(2026, 2, 15);
        given(creditAccountRepository.findIdsWithStatementOrLateFeeDue(today)).willReturn(List.of(1L, 2L));
        willThrow(new IllegalStateException("boom")).given(creditStatementService).closeCyclesAndChargeLateFeesUpTo(1L, today);

        assertThat(creditStatementJob.generateDueStatementsAndChargeLateFees()).isEqualTo(1);

        verify(creditStatementService).closeCyclesAndChargeLateFeesUpTo(1L, today);
        verify(creditStatementService).closeCyclesAndChargeLateFeesUpTo(2L, today);
    }

    @Test
    void versionConflictOnAnAccountIsRetried() {
        LocalDate today = LocalDate.of(2026, 2, 15);
        given(creditAccountRepository.findIdsWithStatementOrLateFeeDue(today)).willReturn(List.of(1L));
        willThrow(new OptimisticLockingFailureException("conflict"))
                .willDoNothing()
                .given(creditStatementService).closeCyclesAndChargeLateFeesUpTo(1L, today);

        assertThat(creditStatementJob.generateDueStatementsAndChargeLateFees()).isZero();

        verify(creditStatementService, times(2)).closeCyclesAndChargeLateFeesUpTo(1L, today);
    }
}
