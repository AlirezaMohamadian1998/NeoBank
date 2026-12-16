package com.neobank.neobank.admin;

import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminCustomerIntegrationTest extends CardIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Test
    void searchFindsCustomersByEmailOrNameAndRecordsTheQuery() throws Exception {
        mockMvc.perform(get("/api/admin/customers").param("query", " LoveLace ").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].customerReference").value(customer.getCustomerReference()))
                .andExpect(jsonPath("$.content[0].email").value(customer.getEmail()));
        mockMvc.perform(get("/api/admin/customers").param("query", "CUSTOMER@EXAMPLE").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1));

        AdminAuditEvent search = adminEvents().getFirst();
        assertThat(search.getEventType()).isEqualTo(AuditEventType.RECORDS_SEARCHED);
        assertThat(search.getTargetType()).isEqualTo(AuditTargetType.CUSTOMER);
        assertThat(search.getSubjectCustomer()).isNull();
        assertThat(objectMapper.readTree(search.getDetails())).isEqualTo(objectMapper.readTree("{\"query\": \"lovelace\"}"));
    }

    @Test
    void searchMatchesWildcardsLiterally() throws Exception {
        mockMvc.perform(get("/api/admin/customers").param("query", "%").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
        mockMvc.perform(get("/api/admin/customers").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void viewingACustomerRecordsTheViewWithTheCustomerAsSubject() throws Exception {
        mockMvc.perform(get("/api/admin/customers/{customerReference}", customer.getCustomerReference()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Ada Lovelace"));

        AdminAuditEvent view = adminEvents().getFirst();
        assertThat(view.getEventType()).isEqualTo(AuditEventType.RECORD_VIEWED);
        assertThat(view.getTargetReference()).isEqualTo(customer.getCustomerReference());
        assertThat(view.getSubjectCustomer().getId()).isEqualTo(customer.getId());
    }

    @Test
    void anAdminSeesTheCustomersRecordsAndEachListIsRecordedOnce() throws Exception {
        savedActiveDebitCard("2".repeat(32), CardSpendingLimits.createNew(new BigDecimal("100.00"), new BigDecimal("250.00")));
        String creditCardReference = issueCreditCard(CurrencyCode.TRY, "3".repeat(32)).cardReference();
        String base = "/api/admin/customers/" + customer.getCustomerReference();

        mockMvc.perform(get(base + "/accounts").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].accountNumber").value(account.getAccountNumber()));
        mockMvc.perform(get(base + "/debit-cards").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].cardReference").value("2".repeat(32)));
        mockMvc.perform(get(base + "/credit-cards").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].cardReference").value(creditCardReference));
        mockMvc.perform(get(base + "/credit-cards/{cardReference}/statements", creditCardReference).with(ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(get(base + "/loans").with(ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(get(base + "/transactions").param("accountNumber", account.getAccountNumber()).with(ADMIN))
                .andExpect(status().isOk());

        List<AdminAuditEvent> events = adminEvents();
        assertThat(events).extracting(AdminAuditEvent::getEventType, AdminAuditEvent::getTargetType)
                .containsExactly(
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.ACCOUNT),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.DEBIT_CARD),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.CREDIT_CARD),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.CREDIT_STATEMENT),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.LOAN),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.TRANSACTION)
                );
        assertThat(events).allSatisfy(event -> assertThat(event.getSubjectCustomer().getId()).isEqualTo(customer.getId()));
        assertThat(objectMapper.readTree(events.get(3).getDetails()).get("cardReference").asString()).isEqualTo(creditCardReference);
        assertThat(objectMapper.readTree(events.getLast().getDetails()).get("accountNumber").asString()).isEqualTo(account.getAccountNumber());
    }

    @Test
    void aMissingCustomerOrRecordIsNotFoundAndRecordsNothing() throws Exception {
        mockMvc.perform(get("/api/admin/customers/{customerReference}", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/customers/{customerReference}/loans/{loanReference}/installments",
                        customer.getCustomerReference(), "a".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());

        assertThat(adminEvents()).isEmpty();
    }

    @Test
    void anAdminsViewsNeverShowInTheCustomersOwnAuditLog() throws Exception {
        mockMvc.perform(get("/api/admin/customers/{customerReference}", customer.getCustomerReference()).with(ADMIN))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/customers/me/audit-events").with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
