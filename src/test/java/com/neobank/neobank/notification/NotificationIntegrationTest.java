package com.neobank.neobank.notification;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.application.ApplicationApproved;
import com.neobank.neobank.application.ApplicationDeclined;
import com.neobank.neobank.application.ApplicationKind;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.loan.InstallmentDueSoon;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.collection.CollectionFailed;
import com.neobank.neobank.loan.collection.CollectionFailureReason;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.outbox.OutboxPublisher;
import com.neobank.neobank.shared.KafkaDeadLetterProbe;
import com.neobank.neobank.shared.KafkaTestContainerConfiguration;
import com.neobank.neobank.shared.MailpitClient;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.transfer.IncomingTransferReceived;
import com.neobank.neobank.transaction.transfer.TransferService;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, KafkaTestContainerConfiguration.class})
class NotificationIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private TransferService transferService;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedNotificationEventCleanupJob processedNotificationEventCleanupJob;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private KafkaDeadLetterProbe kafkaDeadLetterProbe;

    @Autowired
    private MailpitClient mailpit;

    @Autowired
    private ObjectMapper objectMapper;

    private String recipientEmail;

    private Account recipientAccount;

    @BeforeEach
    void setUpRecipient() {
        outboxEventRepository.deleteAll();
        jdbcTemplate.update("DELETE FROM processed_notification_events");
        creditAndSave(account, new BigDecimal("1000.00"));

        // Mailpit is shared by the context, so each test mails its own address
        recipientEmail = "grace-" + UUID.randomUUID() + "@example.com";
        Customer recipient = customerRepository.save(Customer.createNew(recipientEmail, "{bcrypt}encoded-password", "Grace Hopper"));
        recipientAccount = accountRepository.save(Account.createNew(
                "23456789012345", "b".repeat(32), "Grace's Account", AccountType.CURRENT, recipient, CurrencyCode.TRY
        ));
    }

    @Test
    void anIncomingTransferEmailsTheRecipientTheAmountSenderAndAccount() {
        transferTo(recipientAccount, "250.00", "%032x".formatted(1));
        outboxPublisher.publishPendingEvents();

        awaitMailsTo(recipientEmail, 1);
        assertThat(mailpit.subjectsSentTo(recipientEmail)).containsExactly("You received 250.00 TRY");
        assertThat(mailpit.latestText(recipientEmail)).contains("Ada Lovelace sent you 250.00 TRY. It's in Grace's Account, ending in 2345.");
    }

    @Test
    void aFailedCollectionEmailsTheReasonAndTheAmountNeeded() {
        String loanReference = "4".repeat(32);
        ProducerRecord<String, String> record = new ProducerRecord<>(AggregateType.LOAN.getTopic(), loanReference, objectMapper.writeValueAsString(
                new CollectionFailed(loanReference, recipientEmail, LocalDate.of(2026, 2, 15), CollectionFailureReason.ACCOUNT_FROZEN,
                        new BigDecimal("3466.95"), CurrencyCode.TRY, "Grace's Account", "2345")));
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, CollectionFailed.TYPE.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(CollectionFailed.VERSION).getBytes(StandardCharsets.UTF_8));

        kafkaTemplate.send(record);

        awaitMailsTo(recipientEmail, 1);
        assertThat(mailpit.subjectsSentTo(recipientEmail)).containsExactly("We couldn't collect your loan installment");
        assertThat(mailpit.latestText(recipientEmail))
                .contains("due on 2026-02-15, because Grace's Account, ending in 2345, is frozen.")
                .contains("To catch up, 3466.95 TRY is needed now");
    }

    @Test
    void anInstallmentDueSoonEventSendsNoEmailAndIsNotDeadLettered() {
        String loanReference = takeLoan(
                new LoanApplicationRequest(new BigDecimal("20000.00"), 6, account.getAccountNumber(), account.getAccountNumber()),
                "%032x".formatted(10)
        );
        outboxEventRepository.deleteAll();
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanReference, customer.getEmail()).orElseThrow();
        LocalDate firstDueDate = loan.getInstallments().getFirst().getDueDate();

        sendEvent(AggregateType.LOAN, loanReference, InstallmentDueSoon.TYPE,
                new InstallmentDueSoon(loanReference, firstDueDate));

        // Sentinel on the same single-partition LOAN topic proves NotificationConsumer already processed InstallmentDueSoon
        String sentinelLoanRef = "9".repeat(32);
        sendEvent(AggregateType.LOAN, sentinelLoanRef, CollectionFailed.TYPE,
                new CollectionFailed(sentinelLoanRef, recipientEmail, LocalDate.of(2026, 3, 20), CollectionFailureReason.ACCOUNT_FROZEN,
                        new BigDecimal("3466.95"), CurrencyCode.TRY, "Grace's Account", "2345"));

        awaitMailsTo(recipientEmail, 1);
        assertThat(mailpit.subjectsSentTo(recipientEmail)).containsExactly("We couldn't collect your loan installment");

        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + loanReference, null)) {
            consumer.subscribe(List.of(AggregateType.LOAN.getTopic() + "-dlt"));
            List<ConsumerRecord<String, String>> deadLettered = new ArrayList<>();
            consumer.poll(Duration.ofSeconds(1)).forEach(record -> {
                if (loanReference.equals(record.key())) {
                    deadLettered.add(record);
                }
            });
            assertThat(deadLettered).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            LOAN                  | Your loan application was approved        | We approved your loan of 20000.00 TRY and paid it into your account.
            CREDIT_CARD           | Your credit card application was approved | We approved your TRY credit card, with a credit limit of 20000.00 TRY.
            CREDIT_LIMIT_INCREASE | Your credit limit was raised              | your credit card's limit is now 20000.00 TRY.
            """)
    void anApprovedApplicationEmailsWhatWasGranted(ApplicationKind kind, String subject, String text) {
        String applicationReference = "5".repeat(32);

        sendEvent(AggregateType.APPLICATION, applicationReference, ApplicationApproved.TYPE,
                new ApplicationApproved(applicationReference, recipientEmail, kind, new BigDecimal("20000.00"), CurrencyCode.TRY));

        awaitMailsTo(recipientEmail, 1);
        assertThat(mailpit.subjectsSentTo(recipientEmail)).containsExactly(subject);
        assertThat(mailpit.latestText(recipientEmail)).contains(text);
    }

    @Test
    void aDeclinedApplicationEmailsTheReason() {
        String applicationReference = "6".repeat(32);

        sendEvent(AggregateType.APPLICATION, applicationReference, ApplicationDeclined.TYPE,
                new ApplicationDeclined(applicationReference, recipientEmail, ApplicationKind.CREDIT_LIMIT_INCREASE, "Income too low."));

        awaitMailsTo(recipientEmail, 1);
        assertThat(mailpit.subjectsSentTo(recipientEmail)).containsExactly("Your credit limit increase was declined");
        assertThat(mailpit.latestText(recipientEmail))
                .contains("We couldn't approve your credit limit increase.")
                .contains("Reason: Income too low.");
    }

    @Test
    void aTransferBetweenTheCustomersOwnAccountsRecordsNoNotification() {
        Account ownSavings = accountRepository.save(Account.createNew(
                "34567890123456", "c".repeat(32), "Savings", AccountType.CURRENT, customer, CurrencyCode.TRY
        ));

        transferTo(ownSavings, "250.00", "%032x".formatted(1));

        assertThat(outboxEventRepository.findAll()).extracting(OutboxEvent::getType).doesNotContain(IncomingTransferReceived.TYPE);
    }

    @Test
    void aRedeliveredEventIsEmailedOnlyOnce() {
        transferTo(recipientAccount, "250.00", "%032x".formatted(1));
        OutboxEvent first = outboxEventRepository.findAll().stream()
                .filter(event -> IncomingTransferReceived.TYPE.equals(event.getType()))
                .findFirst().orElseThrow();
        outboxPublisher.publishPendingEvents();
        awaitMailsTo(recipientEmail, 1);

        ProducerRecord<String, String> redelivery = new ProducerRecord<>(AggregateType.TRANSFER.getTopic(), first.getAggregateId(), first.getPayload());
        redelivery.headers()
                .add(EventHeaders.ID, first.getId().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, first.getType().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, String.valueOf(first.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(redelivery);
        transferTo(recipientAccount, "10.00", "%032x".formatted(2));
        outboxPublisher.publishPendingEvents();

        // the transfer topic has one partition, so the redelivery is handled before the second transfer's mail
        awaitMailsTo(recipientEmail, 2);
        assertThat(mailpit.subjectsSentTo(recipientEmail)).containsExactlyInAnyOrder("You received 250.00 TRY", "You received 10.00 TRY");
    }

    @Test
    void aMailThatKeepsFailingIsDeadLetteredAndLeftUnprocessed() {
        String transactionReference = transferTo(recipientAccount, "250.00", "%032x".formatted(1));
        UUID eventId = outboxEventRepository.findAll().stream()
                .filter(event -> IncomingTransferReceived.TYPE.equals(event.getType()))
                .findFirst().orElseThrow()
                .getId();

        List<ConsumerRecord<String, String>> deadLettered = new ArrayList<>();
        mailpit.rejectDeliveries();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + transactionReference, null)) {
            consumer.subscribe(List.of(AggregateType.TRANSFER.getTopic() + "-dlt"));
            outboxPublisher.publishPendingEvents();

            Instant deadline = Instant.now().plusSeconds(60);
            while (deadLettered.isEmpty() && Instant.now().isBefore(deadline)) {
                consumer.poll(Duration.ofMillis(500)).forEach(record -> {
                    if (transactionReference.equals(record.key())) {
                        deadLettered.add(record);
                    }
                });
            }
        } finally {
            mailpit.restoreDeliveries();
        }

        assertThat(deadLettered).hasSize(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM processed_notification_events WHERE event_id = ?", Integer.class, eventId)).isZero();
    }

    @Test
    void anUnknownEventTypeIsDeadLetteredWithoutRetries() {
        String key = UUID.randomUUID().toString();
        ProducerRecord<String, String> record = new ProducerRecord<>(AggregateType.TRANSFER.getTopic(), key, "{}");
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, "UnknownEvent".getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "1".getBytes(StandardCharsets.UTF_8));

        assertThat(kafkaDeadLetterProbe.sendAndAwaitDeadLetterWithoutRetries(record)).hasSize(1);
    }

    @Test
    void anUnknownEventVersionIsDeadLetteredWithoutRetries() {
        String key = UUID.randomUUID().toString();
        ProducerRecord<String, String> record = new ProducerRecord<>(AggregateType.TRANSFER.getTopic(), key, "{}");
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, IncomingTransferReceived.TYPE.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "99".getBytes(StandardCharsets.UTF_8));

        assertThat(kafkaDeadLetterProbe.sendAndAwaitDeadLetterWithoutRetries(record)).hasSize(1);
    }

    @Test
    void cleanupDeletesOnlyEventsProcessedBeforeTheRetention() {
        UUID expired = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO processed_notification_events (event_id, processed_at) VALUES (?, ?), (?, ?)",
                expired, Timestamp.from(Instant.now().minus(ProcessedNotificationEventCleanupJob.RETENTION).minus(Duration.ofMinutes(1))),
                recent, Timestamp.from(Instant.now()));

        processedNotificationEventCleanupJob.deleteExpiredEvents();

        assertThat(jdbcTemplate.queryForList("SELECT event_id FROM processed_notification_events", UUID.class)).containsExactly(recent);
    }

    private String transferTo(Account destination, String amount, String idempotencyKey) {
        return transferService.transfer(
                new TransferRequest(new BigDecimal(amount), destination.getAccountNumber(), null, CurrencyCode.TRY, null),
                account.getAccountNumber(),
                customer.getEmail(),
                idempotencyKey
        ).transactionReference();
    }

    private void sendEvent(AggregateType aggregateType, String key, String type, Object payload) {
        ProducerRecord<String, String> record = new ProducerRecord<>(aggregateType.getTopic(), key, objectMapper.writeValueAsString(payload));
        record.headers()
                .add(EventHeaders.ID, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.TYPE, type.getBytes(StandardCharsets.UTF_8))
                .add(EventHeaders.VERSION, "1".getBytes(StandardCharsets.UTF_8));

        kafkaTemplate.send(record);
    }

    private void awaitMailsTo(String email, int count) {
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(mailpit.subjectsSentTo(email)).hasSize(count));
    }
}
