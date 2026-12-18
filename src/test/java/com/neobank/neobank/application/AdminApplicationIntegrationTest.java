package com.neobank.neobank.application;

import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.admin.AdminRepository;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class AdminApplicationIntegrationTest extends CardIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    private static final Instant NOW = Instant.parse("2026-04-15T10:00:00Z");

    private static final Duration VALIDITY = Duration.ofDays(30);

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private AdminRepository adminRepository;

    private Customer otherCustomer;

    @BeforeEach
    void fixNow() {
        mutableClock.setInstant(NOW);
        otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void theListShowsPendingApplicationsOfEveryCustomerOldestFirstAndRecordsTheSearch() throws Exception {
        String newer = save(cardApplication("a", customer, NOW.minus(Duration.ofDays(1)))).getApplicationReference();
        String older = save(cardApplication("b", otherCustomer, NOW.minus(Duration.ofDays(2)))).getApplicationReference();
        save(cardApplication("c", customer, NOW.minus(VALIDITY)));
        decline(save(cardApplication("d", otherCustomer, NOW.minus(Duration.ofDays(3)))));

        mockMvc.perform(get("/api/admin/applications").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].applicationReference", contains(older, newer)))
                .andExpect(jsonPath("$.content[*].customerReference", contains(otherCustomer.getCustomerReference(), customer.getCustomerReference())))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andExpect(jsonPath("$.content[0].decidedBy").doesNotExist())
                .andExpect(jsonPath("$.content[0].declinedAutomatically").doesNotExist());

        AdminAuditEvent search = adminEvents().getFirst();
        assertThat(search.getEventType()).isEqualTo(AuditEventType.RECORDS_SEARCHED);
        assertThat(search.getTargetType()).isEqualTo(AuditTargetType.APPLICATION);
        assertThat(search.getSubjectCustomer()).isNull();
        assertThat(objectMapper.readTree(search.getDetails()).get("statuses").toString()).isEqualTo("[\"PENDING\"]");
    }

    @Test
    void theListFiltersByStatusKindAndCustomer() throws Exception {
        String expired = save(cardApplication("a", customer, NOW.minus(VALIDITY))).getApplicationReference();
        String declined = decline(save(cardApplication("b", otherCustomer, NOW.minus(Duration.ofDays(3))))).getApplicationReference();
        String increase = save(increaseApplication("c", NOW.minus(Duration.ofDays(1)))).getApplicationReference();

        mockMvc.perform(get("/api/admin/applications").param("status", "EXPIRED").param("status", "DECLINED").with(ADMIN))
                .andExpect(jsonPath("$.content[*].applicationReference", contains(expired, declined)))
                .andExpect(jsonPath("$.content[1].decidedBy").value("admin@neobank.test"))
                .andExpect(jsonPath("$.content[1].declinedAutomatically").value(false))
                .andExpect(jsonPath("$.content[1].declineReason").value("Income too low"));
        mockMvc.perform(get("/api/admin/applications").param("kind", "CREDIT_LIMIT_INCREASE").with(ADMIN))
                .andExpect(jsonPath("$.content[*].applicationReference", contains(increase)));
        mockMvc.perform(get("/api/admin/applications")
                        .param("customerReference", otherCustomer.getCustomerReference())
                        .param("status", "DECLINED", "PENDING")
                        .with(ADMIN))
                .andExpect(jsonPath("$.content[*].applicationReference", contains(declined)));

        assertThat(adminEvents().getLast().getSubjectCustomer().getId()).isEqualTo(otherCustomer.getId());
    }

    @Test
    void anUnknownOrMalformedCustomerReferenceIsRejected() throws Exception {
        mockMvc.perform(get("/api/admin/applications").param("customerReference", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/applications").param("customerReference", "not-a-reference").with(ADMIN))
                .andExpect(status().isBadRequest());

        assertThat(adminEvents()).isEmpty();
    }

    @Test
    void aCreditCardApplicationShowsTheSuggestedLimitAndTheViewIsRecorded() throws Exception {
        String reference = save(cardApplication("a", customer, NOW)).getApplicationReference();

        mockMvc.perform(get("/api/admin/applications/{reference}", reference).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("CREDIT_CARD"))
                .andExpect(jsonPath("$.customerReference").value(customer.getCustomerReference()))
                .andExpect(jsonPath("$.creditCard.currency").value("TRY"))
                .andExpect(jsonPath("$.suggestedCreditLimit").value(150000.00));

        AdminAuditEvent view = adminEvents().getFirst();
        assertThat(view.getEventType()).isEqualTo(AuditEventType.RECORD_VIEWED);
        assertThat(view.getTargetType()).isEqualTo(AuditTargetType.APPLICATION);
        assertThat(view.getTargetReference()).isEqualTo(reference);
        assertThat(view.getSubjectCustomer().getId()).isEqualTo(customer.getId());
    }

    @Test
    void otherKindsHaveNoSuggestedLimit() throws Exception {
        String reference = save(increaseApplication("a", NOW)).getApplicationReference();

        mockMvc.perform(get("/api/admin/applications/{reference}", reference).with(ADMIN))
                .andExpect(jsonPath("$.creditLimitIncrease.requestedCreditLimit").value(200000.00))
                .andExpect(jsonPath("$.suggestedCreditLimit").doesNotExist());
    }

    @Test
    void anUnknownApplicationIsNotFoundAndNothingIsRecorded() throws Exception {
        mockMvc.perform(get("/api/admin/applications/{reference}", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Application not found"));

        assertThat(adminEvents()).isEmpty();
    }

    @Test
    void aCustomerCannotUseTheAdminEndpoints() throws Exception {
        mockMvc.perform(get("/api/admin/applications").with(user(customer.getEmail())))
                .andExpect(status().isForbidden());
    }

    private CreditCardApplication cardApplication(String referenceDigit, Customer applicant, Instant submittedAt) {
        return CreditCardApplication.createNew(
                referenceDigit.repeat(32), applicant, CurrencyCode.TRY, new BigDecimal("0.5100"), submittedAt, VALIDITY
        );
    }

    private CreditLimitIncrease increaseApplication(String referenceDigit, Instant submittedAt) throws Exception {
        String cardReference = issueCreditCard(CurrencyCode.TRY, "1".repeat(32)).cardReference();

        return transactionTemplate.execute(status -> CreditLimitIncrease.createNew(
                referenceDigit.repeat(32),
                creditCardRepository.findByCardReference(cardReference).orElseThrow().getCreditAccount(),
                new BigDecimal("200000.00"),
                submittedAt,
                VALIDITY
        ));
    }

    private <T extends Application> T save(T application) {
        return applicationRepository.save(application);
    }

    private Application decline(Application application) {
        return transactionTemplate.execute(status -> {
            Admin admin = adminRepository.findByEmail("admin@neobank.test").orElseThrow();
            Application managed = applicationRepository.findById(application.getId()).orElseThrow();
            managed.decline(admin, "Income too low", false, NOW);
            return managed;
        });
    }

    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
