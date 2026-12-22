package com.neobank.neobank.outbox;

import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class AdminOutboxIntegrationTest {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
    }

    @Test
    void onlyUnpublishedEventsArePendingAndTheOldestSetsTheTime() throws Exception {
        recordEvent("published");
        jdbcTemplate.update("UPDATE outbox_events SET created_at = '2026-03-01T00:00:00Z', published_at = '2026-03-01T00:00:01Z'");
        recordEvent("oldest");
        jdbcTemplate.update("UPDATE outbox_events SET created_at = '2026-03-02T00:00:00Z' WHERE aggregateid = 'oldest'");
        recordEvent("newest");

        mockMvc.perform(get("/api/admin/outbox").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingEvents").value(2))
                .andExpect(jsonPath("$.oldestPendingAt").value("2026-03-02T00:00:00Z"));
    }

    @Test
    void anEmptyOutboxHasNoOldestEvent() throws Exception {
        mockMvc.perform(get("/api/admin/outbox").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingEvents").value(0))
                .andExpect(jsonPath("$.oldestPendingAt").doesNotExist());
    }

    @Test
    void customersAreRefused() throws Exception {
        mockMvc.perform(get("/api/admin/outbox").with(user("customer@example.com"))).andExpect(status().isForbidden());
    }

    private void recordEvent(String aggregateId) {
        transactionTemplate.executeWithoutResult(status ->
                outboxService.record(AggregateType.TRANSFER, aggregateId, "TestEvent", 1, Map.of("n", 1)));
    }
}
