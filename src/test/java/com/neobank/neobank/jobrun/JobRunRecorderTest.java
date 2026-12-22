package com.neobank.neobank.jobrun;

import com.neobank.neobank.admin.AdminProperties;
import com.neobank.neobank.admin.AdminProperties.ConfiguredAdmin;
import com.neobank.neobank.mail.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class JobRunRecorderTest {

    private static final Instant NOW = Instant.parse("2026-03-10T00:30:00Z");

    private final JobRunRepository jobRunRepository = mock(JobRunRepository.class);

    private final MailService mailService = mock(MailService.class);

    private final JobRunRecorder jobRunRecorder = new JobRunRecorder(
            jobRunRepository,
            new AdminProperties(List.of(new ConfiguredAdmin("first@neobank.test", "hash"), new ConfiguredAdmin("second@neobank.test", "hash"))),
            mailService,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @BeforeEach
    void savedRunsAreReturned() {
        given(jobRunRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void aFailedMailToOneAdminStopsNeitherTheOthersNorTheJob() {
        willThrow(new MailSendException("down")).given(mailService)
                .sendJobRunFailed("first@neobank.test", ScheduledJob.LOAN_COLLECTIONS, NOW, 2);

        assertThatCode(() -> jobRunRecorder.record(ScheduledJob.LOAN_COLLECTIONS, () -> 2)).doesNotThrowAnyException();

        verify(mailService).sendJobRunFailed("second@neobank.test", ScheduledJob.LOAN_COLLECTIONS, NOW, 2);
    }

    @Test
    void aRunWithoutFailuresSendsNoMail() {
        jobRunRecorder.record(ScheduledJob.LOAN_COLLECTIONS, () -> 0);

        verifyNoInteractions(mailService);
    }
}
