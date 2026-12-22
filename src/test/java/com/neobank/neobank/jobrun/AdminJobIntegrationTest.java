package com.neobank.neobank.jobrun;

import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class AdminJobIntegrationTest {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    private static final Instant LONG_AGO = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(3, ChronoUnit.DAYS);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JobRunRepository jobRunRepository;

    @BeforeEach
    void setUp() {
        jobRunRepository.deleteAll();
    }

    @Test
    void everyJobIsListedWithItsConfiguredScheduleAndLatestRun() throws Exception {
        saveFinishedRun(ScheduledJob.CREDIT_STATEMENTS, LONG_AGO, 0);
        saveFinishedRun(ScheduledJob.CREDIT_STATEMENTS, LONG_AGO.plusSeconds(60), 2);

        mockMvc.perform(get("/api/admin/jobs").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(ScheduledJob.values().length)))
                .andExpect(jsonPath("$[*].nextRunAt", hasSize(ScheduledJob.values().length)))
                .andExpect(jsonPath("$[*].nextRunAt", everyItem(notNullValue())))
                .andExpect(jsonPath("$[0].job").value("CREDIT_STATEMENTS"))
                .andExpect(jsonPath("$[0].overdue").value(true))
                .andExpect(jsonPath("$[0].lastRun.outcome").value("COMPLETED_WITH_FAILURES"))
                .andExpect(jsonPath("$[0].lastRun.failedItems").value(2))
                .andExpect(jsonPath("$[0].lastRun.error").doesNotExist())
                .andExpect(jsonPath("$[1].lastRun").doesNotExist());
    }

    @Test
    void aJobsRunsAreListedNewestFirstWhateverSortIsAsked() throws Exception {
        saveFinishedRun(ScheduledJob.LOAN_COLLECTIONS, LONG_AGO, 1);
        JobRun failed = JobRun.start(ScheduledJob.LOAN_COLLECTIONS, LONG_AGO.plusSeconds(60));
        failed.fail(new IllegalStateException("boom"), LONG_AGO.plusSeconds(61));
        jobRunRepository.save(failed);
        jobRunRepository.save(JobRun.start(ScheduledJob.LOAN_COLLECTIONS, LONG_AGO.plusSeconds(120)));
        saveFinishedRun(ScheduledJob.RECONCILIATION, LONG_AGO, 0);

        mockMvc.perform(get("/api/admin/jobs/{job}/runs", "LOAN_COLLECTIONS").param("size", "2").param("sort", "startedAt,asc").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].outcome").value("INTERRUPTED"))
                .andExpect(jsonPath("$.content[0].finishedAt").doesNotExist())
                .andExpect(jsonPath("$.content[0].failedItems").doesNotExist())
                .andExpect(jsonPath("$.content[1].outcome").value("FAILED"))
                .andExpect(jsonPath("$.content[1].error").value("java.lang.IllegalStateException: boom"));
    }

    @Test
    void anUnknownJobIsABadRequest() throws Exception {
        mockMvc.perform(get("/api/admin/jobs/{job}/runs", "COFFEE").with(ADMIN)).andExpect(status().isBadRequest());
    }

    @Test
    void customersAreRefused() throws Exception {
        mockMvc.perform(get("/api/admin/jobs").with(user("customer@example.com"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/jobs/{job}/runs", "LOAN_COLLECTIONS").with(user("customer@example.com"))).andExpect(status().isForbidden());
    }

    private void saveFinishedRun(ScheduledJob job, Instant startedAt, int failedItems) {
        JobRun run = JobRun.start(job, startedAt);
        run.complete(failedItems, startedAt.plusSeconds(5));
        jobRunRepository.save(run);
    }
}
