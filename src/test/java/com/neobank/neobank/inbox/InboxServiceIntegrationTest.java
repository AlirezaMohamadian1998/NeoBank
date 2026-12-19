package com.neobank.neobank.inbox;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class InboxServiceIntegrationTest {

    @Autowired
    private InboxService inboxService;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private NotificationCleanupJob notificationCleanupJob;

    @Autowired
    private InboxProperties inboxProperties;

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Customer alice;

    private Customer bob;

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();
        customerRepository.deleteAll();

        alice = customerRepository.save(Customer.createNew("alice@example.com", "{bcrypt}encoded", "Alice Smith"));
        bob = customerRepository.save(Customer.createNew("bob@example.com", "{bcrypt}encoded", "Bob Jones"));
    }

    @Test
    void addStoresNotificationAndSkipsDuplicateWhenDueDateIsNull() {
        String transactionReference = "1".repeat(32);

        boolean first = inboxService.add(
                alice.getId(),
                NotificationKind.TRANSACTION,
                transactionReference,
                null,
                "Deposit",
                "You deposited 100.00 EUR."
        );
        boolean duplicate = inboxService.add(
                alice.getId(),
                NotificationKind.TRANSACTION,
                transactionReference,
                null,
                "Deposit",
                "Duplicate should be ignored."
        );

        assertThat(first).isTrue();
        assertThat(duplicate).isFalse();

        List<Notification> stored = notificationRepository.findAll();
        assertThat(stored).singleElement().satisfies(notification -> {
            assertThat(notification.getNotificationReference()).matches("[0-9a-f]{32}");
            assertThat(notification.getKind()).isEqualTo(NotificationKind.TRANSACTION);
            assertThat(notification.getTargetReference()).isEqualTo(transactionReference);
            assertThat(notification.getDueDate()).isNull();
            assertThat(notification.getTitle()).isEqualTo("Deposit");
            assertThat(notification.getMessage()).isEqualTo("You deposited 100.00 EUR.");
            assertThat(notification.getCreatedAt()).isNotNull();
            assertThat(notification.getReadAt()).isNull();
        });
    }

    @Test
    void addDeduplicatesByDueDateAndAllowsDifferentDueDatesForTheSameLoan() {
        String loanReference = "2".repeat(32);
        LocalDate marchDue = LocalDate.of(2026, 3, 15);
        LocalDate aprilDue = LocalDate.of(2026, 4, 15);

        assertThat(inboxService.add(
                alice.getId(),
                NotificationKind.INSTALLMENT_DUE_SOON,
                loanReference,
                marchDue,
                "Loan payment due soon",
                "March installment due."
        )).isTrue();

        assertThat(inboxService.add(
                alice.getId(),
                NotificationKind.INSTALLMENT_DUE_SOON,
                loanReference,
                marchDue,
                "Loan payment due soon",
                "Duplicate reminder."
        )).isFalse();

        assertThat(inboxService.add(
                alice.getId(),
                NotificationKind.INSTALLMENT_DUE_SOON,
                loanReference,
                aprilDue,
                "Loan payment due soon",
                "April installment due."
        )).isTrue();

        assertThat(notificationRepository.findAll())
                .extracting(Notification::getDueDate)
                .containsExactlyInAnyOrder(marchDue, aprilDue);
    }

    @Test
    void addAllowsSameKindAndReferenceForDifferentCustomers() {
        String transferReference = "3".repeat(32);

        assertThat(inboxService.add(
                alice.getId(),
                NotificationKind.TRANSACTION,
                transferReference,
                null,
                "Transfer sent",
                "You sent 50.00 EUR to Bob Jones."
        )).isTrue();

        assertThat(inboxService.add(
                bob.getId(),
                NotificationKind.TRANSACTION,
                transferReference,
                null,
                "Incoming transfer",
                "Alice Smith sent you 50.00 EUR."
        )).isTrue();

        assertThat(notificationRepository.count()).isEqualTo(2);
    }

    @Test
    void cleanupDeletesOldNotificationsAndKeepsRecentOnes() {
        String expiredTarget = "4".repeat(32);
        String recentTarget = "5".repeat(32);

        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, expiredTarget, null, "Deposit", "Old deposit.");
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, recentTarget, null, "Deposit", "Recent deposit.");

        Instant expiredCreatedAt = Instant.now(clock).minus(inboxProperties.retention()).minus(Duration.ofMinutes(1));
        jdbcTemplate.update(
                "UPDATE notifications SET created_at = ? WHERE target_reference = ?",
                Timestamp.from(expiredCreatedAt), expiredTarget
        );

        notificationCleanupJob.deleteExpiredNotifications();

        assertThat(notificationRepository.findAll())
                .extracting(Notification::getTargetReference)
                .containsExactly(recentTarget);
    }
}
