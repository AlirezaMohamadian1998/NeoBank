package com.neobank.neobank.audit;

import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingRequest;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.List;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccountAndCardAuditIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);

    @Test
    void freezingAndUnfreezingAnAccountAreRecorded() throws Exception {
        mockMvc.perform(post("/api/accounts/{accountNumber}/freeze", account.getAccountNumber())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/accounts/{accountNumber}/unfreeze", account.getAccountNumber())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        assertThat(events()).extracting(AuditEvent::getEventType, AuditEvent::getTargetType, AuditEvent::getTargetReference)
                .containsExactly(
                        tuple(AuditEventType.ACCOUNT_FROZEN, AuditTargetType.ACCOUNT, account.getAccountNumber()),
                        tuple(AuditEventType.ACCOUNT_UNFROZEN, AuditTargetType.ACCOUNT, account.getAccountNumber())
                );
    }

    @Test
    void aRefusedFreezeRecordsNothing() throws Exception {
        mockMvc.perform(post("/api/accounts/{accountNumber}/unfreeze", account.getAccountNumber())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isConflict());

        assertThat(events()).isEmpty();
    }

    @Test
    void aDebitCardStatusChangeKeepsTheOldAndNewStatus() throws Exception {
        savedActiveDebitCard(CARD_REFERENCE, limits("100.00", "250.00"));

        mockMvc.perform(patch("/api/debit-cards/{cardReference}/status/{status}", CARD_REFERENCE, "FROZEN")
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        AuditEvent event = events().getFirst();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.CARD_STATUS_CHANGED);
        assertThat(event.getTargetType()).isEqualTo(AuditTargetType.DEBIT_CARD);
        assertThat(event.getTargetReference()).isEqualTo(CARD_REFERENCE);
        assertDetails(event, "{\"from\": \"ACTIVE\", \"to\": \"FROZEN\"}");
    }

    @Test
    void aDebitCardLimitChangeKeepsTheOldAndNewLimits() throws Exception {
        DebitCard debitCard = savedActiveDebitCard(CARD_REFERENCE, limits("100.00", "250.00"));

        mockMvc.perform(put("/api/debit-cards/{cardReference}/spending-limits", debitCard.getCardReference())
                        .with(user(customer.getEmail())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CardSpendingLimitsUpdateRequest(new BigDecimal("50.00"), new BigDecimal("200.00")))))
                .andExpect(status().isOk());

        AuditEvent event = events().getFirst();
        assertThat(event.getEventType()).isEqualTo(AuditEventType.CARD_SPENDING_LIMITS_CHANGED);
        assertThat(event.getTargetType()).isEqualTo(AuditTargetType.DEBIT_CARD);
        assertDetails(event, """
                {"from": {"perTransactionLimit": 100.00, "dailyLimit": 250.00},
                 "to": {"perTransactionLimit": 50.00, "dailyLimit": 200.00}}
                """);
    }

    @Test
    void creditCardChangesAreRecordedAgainstTheCreditCard() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard(CurrencyCode.TRY, "3".repeat(32));

        mockMvc.perform(put("/api/credit-cards/{cardReference}/spending-limits", issued.cardReference())
                        .with(user(customer.getEmail())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CardSpendingLimitsUpdateRequest(new BigDecimal("50.00"), new BigDecimal("200.00")))))
                .andExpect(status().isOk());

        List<AuditEvent> events = events();
        assertThat(events).extracting(AuditEvent::getEventType)
                .containsExactly(AuditEventType.CARD_STATUS_CHANGED, AuditEventType.CARD_SPENDING_LIMITS_CHANGED);
        assertThat(events).allSatisfy(event -> {
            assertThat(event.getTargetType()).isEqualTo(AuditTargetType.CREDIT_CARD);
            assertThat(event.getTargetReference()).isEqualTo(issued.cardReference());
        });
        assertDetails(events.getFirst(), "{\"from\": \"INACTIVE\", \"to\": \"ACTIVE\"}");
    }

    @Test
    void closingACreditAccountIsRecordedAgainstTheCreditAccount() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard(CurrencyCode.TRY, "3".repeat(32));

        String quoteId = objectMapper.readTree(
                mockMvc.perform(post("/api/credit-accounts/{accountNumber}/payoff-quotes", issued.creditAccountNumber())
                                .with(user(customer.getEmail())).with(csrf()))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("quoteId").asString();

        mockMvc.perform(post("/api/credit-accounts/{accountNumber}/close", issued.creditAccountNumber())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditAccountClosingRequest(quoteId, account.getAccountNumber(), null)))
                        .header("Idempotency-Key", "4".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        AuditEvent closingEvent = events().getLast();
        assertThat(closingEvent.getEventType()).isEqualTo(AuditEventType.CREDIT_ACCOUNT_CLOSED);
        assertThat(closingEvent.getTargetType()).isEqualTo(AuditTargetType.CREDIT_ACCOUNT);
        assertThat(closingEvent.getTargetReference()).isEqualTo(issued.creditAccountNumber());
    }

    // The card fixture applies for its card and approves it, which this test isn't about
    private List<AuditEvent> events() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(event -> event.getTargetType() != AuditTargetType.APPLICATION)
                .toList();
    }

    private void assertDetails(AuditEvent event, String expectedJson) {
        assertThat(objectMapper.readTree(event.getDetails())).isEqualTo(objectMapper.readTree(expectedJson));
    }

    private static CardSpendingLimits limits(String perTransaction, String daily) {
        return CardSpendingLimits.createNew(new BigDecimal(perTransaction), new BigDecimal(daily));
    }
}
