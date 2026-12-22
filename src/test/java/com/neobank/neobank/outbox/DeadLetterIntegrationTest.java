package com.neobank.neobank.outbox;

import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.customer.PasswordChanged;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.RecordsToDelete;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class DeadLetterIntegrationTest {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DeadLetterService deadLetterService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private Admin kafkaAdminClient;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MailpitClient mailpit;

    @BeforeEach
    void setUp() throws Exception {
        // -1 deletes everything
        Map<TopicPartition, RecordsToDelete> allDeadLetters = new HashMap<>();
        for (AggregateType type : AggregateType.values()) {
            for (int partition = 0; partition < type.getPartitions(); partition++) {
                allDeadLetters.put(new TopicPartition(type.getDeadLetterTopic(), partition), RecordsToDelete.beforeOffset(-1));
            }
        }
        kafkaAdminClient.deleteRecords(allDeadLetters).all().get();
    }

    @Test
    void deadLettersAreCountedPerTopicOverAllItsPartitions() throws Exception {
        for (int partition = 0; partition < AggregateType.INTERNAL_ACCOUNT.getPartitions(); partition++) {
            kafkaTemplate.send(new ProducerRecord<>(AggregateType.INTERNAL_ACCOUNT.getDeadLetterTopic(), partition, "key", "{}")).join();
        }
        kafkaTemplate.send(AggregateType.LOAN.getDeadLetterTopic(), "key", "{}").join();

        mockMvc.perform(get("/api/admin/dead-letters").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalWaiting").value(4))
                .andExpect(jsonPath("$.topics", hasSize(AggregateType.values().length)))
                .andExpect(jsonPath("$.topics[?(@.topic == 'neobank.internal-account')].waiting").value(3))
                .andExpect(jsonPath("$.topics[?(@.topic == 'neobank.loan')].waiting").value(1))
                .andExpect(jsonPath("$.topics[?(@.topic == 'neobank.customer')].waiting").value(0));
    }

    @Test
    void customersAreRefused() throws Exception {
        mockMvc.perform(get("/api/admin/dead-letters").with(user("customer@example.com"))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/dead-letters/retry").with(user("customer@example.com")).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    void aRetriedMailIsSentUnlessItsEventWasAlreadyHandled() throws Exception {
        String handledEmail = UUID.randomUUID() + "@example.com";
        String waitingEmail = UUID.randomUUID() + "@example.com";
        UUID handledEvent = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO processed_notification_events (event_id, processed_at) VALUES (?, now())", handledEvent);
        deadLetter(AggregateType.CUSTOMER, handledEvent, PasswordChanged.TYPE, new PasswordChanged(handledEmail));
        deadLetter(AggregateType.CUSTOMER, UUID.randomUUID(), PasswordChanged.TYPE, new PasswordChanged(waitingEmail));

        retry().andExpect(status().isOk()).andExpect(jsonPath("$.retriedEvents").value(2));

        // Both are in one partition, so the handled one has been passed over once the other's mail is there
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(mailpit.subjectsSentTo(waitingEmail)).containsExactly("Your password was changed"));
        assertThat(mailpit.subjectsSentTo(handledEmail)).isEmpty();
        assertThat(deadLetterService.getDeadLetters().totalWaiting()).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT details ->> 'retriedEvents' FROM audit_events WHERE event_type = 'DEAD_LETTERS_RETRIED' ORDER BY id DESC LIMIT 1", String.class))
                .isEqualTo("2");
    }

    @Test
    void anEventThatStillFailsWaitsAgainAndDoesNotMultiply() throws Exception {
        // Two consumers read Loan events, so each dead-letters this one
        UUID event = UUID.randomUUID();
        deadLetter(AggregateType.LOAN, event, "NoSuchEvent", Map.of());
        deadLetter(AggregateType.LOAN, event, "NoSuchEvent", Map.of());

        for (int attempt = 0; attempt < 2; attempt++) {
            retry().andExpect(status().isOk()).andExpect(jsonPath("$.retriedEvents").value(1));

            await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                    assertThat(deadLetterService.getDeadLetters().totalWaiting()).isEqualTo(2));
        }
    }

    @Test
    void deadLettersAreKeptWhenKafkaDoesNotTakeThem() {
        deadLetter(AggregateType.CUSTOMER, UUID.randomUUID(), PasswordChanged.TYPE, new PasswordChanged("kept@example.com"));
        KafkaTemplate<String, String> failingTemplate = mock();
        given(failingTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .willReturn(CompletableFuture.failedFuture(new KafkaException("down")));
        DeadLetterService failingService = new DeadLetterService(
                kafkaAdminClient, consumerFactory, failingTemplate, auditLogService);

        assertThatThrownBy(() -> failingService.retryDeadLetters("admin:admin@neobank.test")).isInstanceOf(KafkaUnavailableException.class);

        assertThat(deadLetterService.getDeadLetters().totalWaiting()).isEqualTo(1);
    }

    @Test
    void retryingWithoutDeadLettersSendsNothing() throws Exception {
        retry().andExpect(status().isOk()).andExpect(jsonPath("$.retriedEvents").value(0));
    }

    private ResultActions retry() throws Exception {
        return mockMvc.perform(post("/api/admin/dead-letters/retry").with(ADMIN).with(csrf()));
    }

    private void deadLetter(AggregateType aggregateType, UUID eventId, String type, Object payload) {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                aggregateType.getDeadLetterTopic(), 0, eventId.toString(), objectMapper.writeValueAsString(payload));
        record.headers()
                .add(EventHeaders.ID, eventId.toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "1".getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }
}
