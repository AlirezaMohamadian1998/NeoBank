package com.neobank.neobank.application;

import com.neobank.neobank.application.dto.ApplicationApprovalRequest;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.card.credit.dto.CreditCardApplicationRequest;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class AdminCreditCardApprovalIntegrationTest extends CardIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    private static final Instant SUBMITTED_AT = Instant.parse("2026-04-15T10:00:00Z");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void fixNow() {
        mutableClock.setInstant(SUBMITTED_AT);
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void approvingOpensTheCreditAccountWithTheAdminsLimitAndTheRateFixedWhenApplying() throws Exception {
        String reference = applyForCreditCard();
        mutableClock.setInstant(Instant.parse("2026-04-20T09:00:00Z"));

        String cardReference = objectMapper.readTree(approve(reference, new ApplicationApprovalRequest(new BigDecimal("80000.00")))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("APPROVED"))
                        .andExpect(jsonPath("$.decidedBy").value("admin@neobank.test"))
                        .andReturn().getResponse().getContentAsString())
                .get("creditCard").get("cardReference").asString();

        String accountNumber = objectMapper.readTree(
                mockMvc.perform(get("/api/credit-cards/{cardReference}", cardReference).with(user(customer.getEmail())))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("INACTIVE"))
                        .andExpect(jsonPath("$.expirationYearMonth").exists())
                        .andReturn().getResponse().getContentAsString()
        ).get("creditAccountNumber").asString();
        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", accountNumber).with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.creditLimit").value(80000.00))
                .andExpect(jsonPath("$.availableCredit").value(80000.00))
                .andExpect(jsonPath("$.annualInterestRate").value(0.5100));
        mockMvc.perform(get("/api/applications/{reference}", reference).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.creditCard.cardReference").value(cardReference));

        AdminAuditEvent event = adminEvents().getFirst();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.APPLICATION_APPROVED);
        assertThat(event.getTargetReference()).isEqualTo(reference);
        OutboxEvent decision = outboxEventRepository.findAll().stream()
                .filter(outboxEvent -> outboxEvent.getAggregateId().equals(reference))
                .findFirst().orElseThrow();
        assertThat(decision.getType()).isEqualTo(ApplicationApproved.TYPE);
        assertThat(objectMapper.readValue(decision.getPayload(), ApplicationApproved.class)).isEqualTo(new ApplicationApproved(
                reference, customer.getEmail(), ApplicationKind.CREDIT_CARD, new BigDecimal("80000.00"), CurrencyCode.TRY));
    }

    @Test
    void aCreditCardApprovalNeedsACreditLimitAndTheApplicationStaysPending() throws Exception {
        String reference = applyForCreditCard();

        approve(reference, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid application approval"));
        approve(reference, new ApplicationApprovalRequest(null))
                .andExpect(status().isBadRequest());

        assertPendingWithNothingOpened(reference);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "-100.00", "100.001"})
    void anInvalidCreditLimitIsRejectedAndTheApplicationStaysPending(String creditLimit) throws Exception {
        String reference = applyForCreditCard();

        approve(reference, new ApplicationApprovalRequest(new BigDecimal(creditLimit)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.creditLimit").exists());

        assertPendingWithNothingOpened(reference);
    }

    @Test
    void aLoanApprovalTakesNoCreditLimit() throws Exception {
        String reference = objectMapper.readTree(mockMvc.perform(post("/api/loan-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoanApplicationRequest(
                                new BigDecimal("20000.00"), 12, account.getAccountNumber(), account.getAccountNumber()
                        )))
                        .header("Idempotency-Key", "b".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("applicationReference").asString();

        approve(reference, new ApplicationApprovalRequest(new BigDecimal("5000.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid application approval"));

        assertThat(loanRepository.count()).isZero();
    }

    private String applyForCreditCard() throws Exception {
        String body = mockMvc.perform(post("/api/credit-card-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditCardApplicationRequest(CurrencyCode.TRY)))
                        .header("Idempotency-Key", "a".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readTree(body).get("applicationReference").asString();
    }

    private ResultActions approve(String reference, ApplicationApprovalRequest request) throws Exception {
        var approval = post("/api/admin/applications/{reference}/approve", reference).with(ADMIN).with(csrf());

        if(request != null) {
            approval.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(request));
        }

        return mockMvc.perform(approval);
    }

    private void assertPendingWithNothingOpened(String reference) throws Exception {
        mockMvc.perform(get("/api/admin/applications/{reference}", reference).with(ADMIN))
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(creditAccountRepository.count()).isZero();
    }

    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
