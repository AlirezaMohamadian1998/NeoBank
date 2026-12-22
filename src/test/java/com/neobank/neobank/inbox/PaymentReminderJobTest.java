package com.neobank.neobank.inbox;

import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.creditaccount.statement.StatementPaymentReminder;
import com.neobank.neobank.jobrun.JobRunRecorder;
import com.neobank.neobank.loan.InstallmentDueSoon;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanInstallmentRepository;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PaymentReminderJobTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 8);

    private final CreditStatementRepository creditStatementRepository = mock(CreditStatementRepository.class);

    private final LoanInstallmentRepository loanInstallmentRepository = mock(LoanInstallmentRepository.class);

    private final OutboxService outboxService = mock(OutboxService.class);

    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    private final PaymentReminderJob paymentReminderJob = new PaymentReminderJob(
            creditStatementRepository,
            loanInstallmentRepository,
            outboxService,
            new TransactionTemplate(transactionManager),
            mock(JobRunRecorder.class),
            Clock.fixed(Instant.parse("2026-03-08T00:20:00Z"), ZoneOffset.UTC)
    );

    @Test
    void oneFailingStatementReminderDoesNotStopTheOthers() {
        CreditStatement failing = statement("1".repeat(14), "a".repeat(32));
        CreditStatement other = statement("2".repeat(14), "b".repeat(32));
        given(creditStatementRepository.findUnclosedPositiveDueBetween(TODAY, TODAY.plusDays(3))).willReturn(List.of(failing, other));
        willThrow(new IllegalStateException("boom")).given(outboxService).record(any(), eq("1".repeat(14)), any(), anyInt(), any());

        assertThat(paymentReminderJob.sendPaymentReminders()).isEqualTo(1);

        verify(outboxService).record(AggregateType.CREDIT_ACCOUNT, "2".repeat(14), StatementPaymentReminder.TYPE,
                StatementPaymentReminder.VERSION, new StatementPaymentReminder("b".repeat(32)));
        verify(transactionManager).rollback(any());
        verify(transactionManager).commit(any());
    }

    @Test
    void oneFailingInstallmentReminderDoesNotStopTheOthers() {
        LoanInstallment failing = installment("a".repeat(32));
        LoanInstallment other = installment("b".repeat(32));
        given(loanInstallmentRepository.findUnpaidDueBetween(TODAY.plusDays(1), TODAY.plusDays(3))).willReturn(List.of(failing, other));
        willThrow(new IllegalStateException("boom")).given(outboxService).record(any(), eq("a".repeat(32)), any(), anyInt(), any());

        assertThat(paymentReminderJob.sendPaymentReminders()).isEqualTo(1);

        verify(outboxService).record(AggregateType.LOAN, "b".repeat(32), InstallmentDueSoon.TYPE,
                InstallmentDueSoon.VERSION, new InstallmentDueSoon("b".repeat(32), TODAY.plusDays(2)));
        verify(transactionManager).rollback(any());
        verify(transactionManager).commit(any());
    }

    private static CreditStatement statement(String accountNumber, String statementReference) {
        CreditStatement statement = mock(CreditStatement.class, RETURNS_DEEP_STUBS);
        given(statement.getStatementReference()).willReturn(statementReference);
        given(statement.getCreditAccount().getAccountNumber()).willReturn(accountNumber);
        return statement;
    }

    private static LoanInstallment installment(String loanReference) {
        LoanInstallment installment = mock(LoanInstallment.class, RETURNS_DEEP_STUBS);
        given(installment.getLoan().getLoanReference()).willReturn(loanReference);
        given(installment.getDueDate()).willReturn(TODAY.plusDays(2));
        return installment;
    }
}
