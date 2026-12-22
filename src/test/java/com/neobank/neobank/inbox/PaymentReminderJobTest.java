package com.neobank.neobank.inbox;

import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.loan.LoanInstallmentRepository;
import com.neobank.neobank.outbox.OutboxService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PaymentReminderJobTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 8);

    private final CreditStatementRepository creditStatementRepository = mock(CreditStatementRepository.class);

    private final LoanInstallmentRepository loanInstallmentRepository = mock(LoanInstallmentRepository.class);

    private final PaymentReminderJob paymentReminderJob = new PaymentReminderJob(
            creditStatementRepository,
            loanInstallmentRepository,
            mock(OutboxService.class),
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
            mock(JobRunRecorder.class),
            Clock.fixed(Instant.parse("2026-03-08T00:20:00Z"), ZoneOffset.UTC)
    );

    @Test
    void failingStatementRemindersCountAsOneFailedItemAndDoNotStopTheInstallmentOnes() {
        given(creditStatementRepository.findUnclosedPositiveDueBetween(TODAY, TODAY.plusDays(3)))
                .willThrow(new IllegalStateException("boom"));

        assertThat(paymentReminderJob.sendPaymentReminders()).isEqualTo(1);

        verify(loanInstallmentRepository).findUnpaidDueBetween(TODAY.plusDays(1), TODAY.plusDays(3));
    }
}
