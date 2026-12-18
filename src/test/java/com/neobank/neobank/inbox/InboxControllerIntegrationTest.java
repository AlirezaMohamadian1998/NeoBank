package com.neobank.neobank.inbox;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, MutableClockConfiguration.class})
class InboxControllerIntegrationTest {

    private static final Instant START = Instant.parse("2026-03-10T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InboxService inboxService;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private MutableClock mutableClock;

    private Customer alice;

    private Customer bob;

    @BeforeEach
    void setUp() {
        mutableClock.setInstant(START);
        notificationRepository.deleteAll();
        customerRepository.deleteAll();

        alice = customerRepository.save(Customer.createNew("alice@example.com", "{bcrypt}encoded", "Alice Smith"));
        bob = customerRepository.save(Customer.createNew("bob@example.com", "{bcrypt}encoded", "Bob Jones"));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void listsOwnNotificationsNewestFirstAndOmitsNullOptionalFields() throws Exception {
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "1".repeat(32), null, "Deposit", "You deposited 100.00 EUR.");

        mutableClock.setInstant(START.plus(Duration.ofMinutes(5)));
        inboxService.add(
                alice.getId(),
                NotificationKind.INSTALLMENT_DUE_SOON,
                "2".repeat(32),
                LocalDate.of(2026, 3, 15),
                "Loan payment due soon",
                "Installment due on 2026-03-15."
        );

        mutableClock.setInstant(START.plus(Duration.ofMinutes(10)));
        inboxService.add(bob.getId(), NotificationKind.TRANSACTION, "3".repeat(32), null, "Bob deposit", "Bob deposited 50.00 EUR.");

        mockMvc.perform(get("/api/customers/me/notifications")
                        .param("sort", "createdAt,ASC")
                        .with(user(alice.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].kind").value("INSTALLMENT_DUE_SOON"))
                .andExpect(jsonPath("$.content[0].targetReference").value("2".repeat(32)))
                .andExpect(jsonPath("$.content[0].dueDate").value("2026-03-15"))
                .andExpect(jsonPath("$.content[0].title").value("Loan payment due soon"))
                .andExpect(jsonPath("$.content[0].readAt").doesNotExist())
                .andExpect(jsonPath("$.content[1].kind").value("TRANSACTION"))
                .andExpect(jsonPath("$.content[1].dueDate").doesNotExist())
                .andExpect(jsonPath("$.content[1].readAt").doesNotExist());
    }

    @Test
    void filtersUnreadNotificationsAndCapsPageSizeAtMaximum() throws Exception {
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "1".repeat(32), null, "First", "First message.");
        mutableClock.setInstant(START.plus(Duration.ofMinutes(1)));
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "2".repeat(32), null, "Second", "Second message.");

        String firstRef = notificationRepository.findAll().stream()
                .filter(n -> n.getTargetReference().equals("1".repeat(32)))
                .findFirst()
                .orElseThrow()
                .getNotificationReference();

        mutableClock.setInstant(START.plus(Duration.ofMinutes(2)));
        mockMvc.perform(post("/api/customers/me/notifications/{ref}/read", firstRef)
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/customers/me/notifications")
                        .param("unread", "true")
                        .param("size", "500")
                        .with(user(alice.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].targetReference").value("2".repeat(32)))
                .andExpect(jsonPath("$.page.size").value(100));
    }

    @Test
    void unreadCountCountsOnlySignedInCustomersUnreadNotifications() throws Exception {
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "1".repeat(32), null, "One", "Message one.");
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "2".repeat(32), null, "Two", "Message two.");
        inboxService.add(bob.getId(), NotificationKind.TRANSACTION, "3".repeat(32), null, "Bob", "Bob message.");

        mockMvc.perform(get("/api/customers/me/notifications/unread-count")
                        .with(user(alice.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(2));
    }

    @Test
    void markReadSetsReadAtOnceAndKeepsOriginalTimestampOnRepeat() throws Exception {
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "1".repeat(32), null, "Deposit", "Deposited 10.00 EUR.");
        String notificationRef = notificationRepository.findAll().getFirst().getNotificationReference();

        Instant firstRead = START.plus(Duration.ofMinutes(10));
        mutableClock.setInstant(firstRead);
        mockMvc.perform(post("/api/customers/me/notifications/{ref}/read", notificationRef)
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notificationReference").value(notificationRef))
                .andExpect(jsonPath("$.readAt").value(firstRead.toString()));

        mutableClock.setInstant(START.plus(Duration.ofMinutes(30)));
        mockMvc.perform(post("/api/customers/me/notifications/{ref}/read", notificationRef)
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").value(firstRead.toString()));

        mockMvc.perform(get("/api/customers/me/notifications/unread-count")
                        .with(user(alice.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));
    }

    @Test
    void markReadReturnsNotFoundForAnotherCustomersReferenceAndBadRequestForMalformedReference() throws Exception {
        inboxService.add(bob.getId(), NotificationKind.TRANSACTION, "1".repeat(32), null, "Bob", "Bob message.");
        String bobRef = notificationRepository.findAll().getFirst().getNotificationReference();

        mockMvc.perform(post("/api/customers/me/notifications/{ref}/read", bobRef)
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Notification not found"));

        mockMvc.perform(post("/api/customers/me/notifications/{ref}/read", "f".repeat(32))
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/customers/me/notifications/{ref}/read", "not-a-valid-ref")
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void markAllReadMarksOnlyOwnUnreadNotificationsAndPreservesExistingReadAt() throws Exception {
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "1".repeat(32), null, "First", "First message.");
        inboxService.add(alice.getId(), NotificationKind.TRANSACTION, "2".repeat(32), null, "Second", "Second message.");
        inboxService.add(bob.getId(), NotificationKind.TRANSACTION, "3".repeat(32), null, "Bob", "Bob message.");

        String aliceFirstRef = notificationRepository.findAll().stream()
                .filter(n -> n.getTargetReference().equals("1".repeat(32)))
                .findFirst()
                .orElseThrow()
                .getNotificationReference();

        Instant earlierRead = START.plus(Duration.ofMinutes(5));
        mutableClock.setInstant(earlierRead);
        mockMvc.perform(post("/api/customers/me/notifications/{ref}/read", aliceFirstRef)
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isOk());

        Instant readAllTime = START.plus(Duration.ofMinutes(20));
        mutableClock.setInstant(readAllTime);
        mockMvc.perform(post("/api/customers/me/notifications/read-all")
                        .with(user(alice.getEmail()))
                        .with(csrf()))
                .andExpect(status().isOk());

        List<Notification> stored = notificationRepository.findAll();
        assertThat(stored).filteredOn(n -> n.getTargetReference().equals("1".repeat(32)))
                .singleElement().extracting(Notification::getReadAt).isEqualTo(earlierRead);
        assertThat(stored).filteredOn(n -> n.getTargetReference().equals("2".repeat(32)))
                .singleElement().extracting(Notification::getReadAt).isEqualTo(readAllTime);
        assertThat(stored).filteredOn(n -> n.getTargetReference().equals("3".repeat(32)))
                .singleElement().extracting(Notification::getReadAt).isNull();
    }

    @Test
    void requiresAuthenticatedCustomer() throws Exception {
        mockMvc.perform(get("/api/customers/me/notifications"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/customers/me/notifications")
                        .with(user("admin@neobank.test").roles("ADMIN")))
                .andExpect(status().isForbidden());
    }
}
