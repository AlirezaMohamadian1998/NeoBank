package com.neobank.neobank.application;

import com.neobank.neobank.application.dto.ApplicationApprovalRequest;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.creditaccount.dto.CreditLimitIncreaseRequest;
import com.neobank.neobank.outbox.OutboxEvent;
import com.neobank.neobank.outbox.OutboxEventRepository;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminCreditLimitIncreaseApprovalIntegrationTest extends CardIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private String cardReference;

    private String accountNumber;

    private String reference;

    @BeforeEach
    void applyForAnIncrease() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard(CurrencyCode.TRY, "1".repeat(32));
        cardReference = issued.cardReference();
        accountNumber = issued.creditAccountNumber();
        purchase(cardReference, account.getAccountNumber(), "1000.00", CurrencyCode.TRY, "2".repeat(32))
                .andExpect(status().isCreated());

        String body = mockMvc.perform(post("/api/credit-accounts/{accountNumber}/credit-limit-increases", accountNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditLimitIncreaseRequest(new BigDecimal("200000.00"))))
                        .header("Idempotency-Key", "3".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        reference = objectMapper.readTree(body).get("applicationReference").asString();
    }

    @Test
    void approvingRaisesTheCreditLimitToWhatTheAdminGrants() throws Exception {
        approve(new BigDecimal("180000.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.creditLimitIncrease.requestedCreditLimit").value(200000.00))
                .andExpect(jsonPath("$.creditLimitIncrease.approvedCreditLimit").value(180000.00));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", accountNumber).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.creditLimit").value(180000.00))
                .andExpect(jsonPath("$.availableCredit").value(179000.00));
        assertThat(auditEventRepository.findAll())
                .anyMatch(event -> event.getEventType() == AuditEventType.APPLICATION_APPROVED && reference.equals(event.getTargetReference()));
        OutboxEvent decision = outboxEventRepository.findAll().stream()
                .filter(outboxEvent -> outboxEvent.getAggregateId().equals(reference))
                .findFirst().orElseThrow();
        assertThat(decision.getType()).isEqualTo(ApplicationApproved.TYPE);
        assertThat(objectMapper.readValue(decision.getPayload(), ApplicationApproved.class)).isEqualTo(new ApplicationApproved(
                reference, customer.getEmail(), ApplicationKind.CREDIT_LIMIT_INCREASE, new BigDecimal("180000.00"), CurrencyCode.TRY));
    }

    @Test
    void theRequestedLimitCanBeGrantedInFull() throws Exception {
        approve(new BigDecimal("200000.00"))
                .andExpect(status().isOk());

        purchase(cardReference, account.getAccountNumber(), "199000.00", CurrencyCode.TRY, "4".repeat(32))
                .andExpect(status().isCreated());
    }

    @ParameterizedTest
    @CsvSource({
            "150000.00, The credit limit must be above the current limit of 150000.00",
            "100000.00, The credit limit must be above the current limit of 150000.00",
            "200000.01, The credit limit can't be above the requested limit of 200000.00"
    })
    void aLimitOutsideTheCurrentAndRequestedOnesIsRejectedAndTheApplicationStaysPending(String creditLimit, String detail) throws Exception {
        approve(new BigDecimal(creditLimit))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid application approval"))
                .andExpect(jsonPath("$.detail").value(detail));

        assertStillPendingAtTheOldLimit();
    }

    @Test
    void anIncreaseNeedsACreditLimitToBeApproved() throws Exception {
        mockMvc.perform(post("/api/admin/applications/{reference}/approve", reference).with(ADMIN).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("A Credit Limit Increase needs a credit limit to be approved"));

        assertStillPendingAtTheOldLimit();
    }

    private ResultActions approve(BigDecimal creditLimit) throws Exception {
        return mockMvc.perform(post("/api/admin/applications/{reference}/approve", reference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ApplicationApprovalRequest(creditLimit)))
                .with(ADMIN).with(csrf()));
    }

    private void assertStillPendingAtTheOldLimit() throws Exception {
        mockMvc.perform(get("/api/admin/applications/{reference}", reference).with(ADMIN))
                .andExpect(jsonPath("$.status").value("PENDING"));
        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", accountNumber).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.creditLimit").value(150000.00));
    }
}
