package com.neobank.neobank.admin;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.creditaccount.statement.CreditStatementJob;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class AdminCustomerIntegrationTest extends CardIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CreditStatementJob creditStatementJob;

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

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
        CreditCardRetrieveResponse creditCard = issueCreditCard(CurrencyCode.TRY, "3".repeat(32));
        String base = "/api/admin/customers/" + customer.getCustomerReference();

        mockMvc.perform(get(base + "/accounts").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].accountNumber").value(account.getAccountNumber()));
        mockMvc.perform(get(base + "/debit-cards").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].cardReference").value("2".repeat(32)));
        mockMvc.perform(get(base + "/credit-cards").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].cardReference").value(creditCard.cardReference()));
        mockMvc.perform(get(base + "/credit-accounts").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].accountNumber").value(creditCard.creditAccountNumber()));
        mockMvc.perform(get(base + "/credit-accounts/{accountNumber}/statements", creditCard.creditAccountNumber()).with(ADMIN))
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
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.CREDIT_ACCOUNT),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.CREDIT_STATEMENT),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.LOAN),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.TRANSACTION)
                );
        assertThat(events).allSatisfy(event -> assertThat(event.getSubjectCustomer().getId()).isEqualTo(customer.getId()));
        assertThat(objectMapper.readTree(events.get(4).getDetails()).get("accountNumber").asString()).isEqualTo(creditCard.creditAccountNumber());
        assertThat(objectMapper.readTree(events.getLast().getDetails()).get("accountNumber").asString()).isEqualTo(account.getAccountNumber());
    }

    @Test
    void openingOneRecordIsRecordedWithThatRecord() throws Exception {
        savedActiveDebitCard("2".repeat(32), CardSpendingLimits.createNew(new BigDecimal("100.00"), new BigDecimal("250.00")));
        CreditCardRetrieveResponse creditCard = issueCreditCard(CurrencyCode.TRY, "3".repeat(32));
        Loan loan = loanRepository.save(Loan.createNew(
                "a".repeat(32), "b".repeat(32), customer, account, account,
                new BigDecimal("20000.00"), new BigDecimal("0.4499"), 12, LocalDate.of(2026, 1, 15)
        ));
        String base = "/api/admin/customers/" + customer.getCustomerReference();

        mockMvc.perform(get(base + "/accounts/{accountNumber}", account.getAccountNumber()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(account.getAccountNumber()));
        mockMvc.perform(get(base + "/debit-cards/{cardReference}", "2".repeat(32)).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cardReference").value("2".repeat(32)));
        mockMvc.perform(get(base + "/credit-cards/{cardReference}", creditCard.cardReference()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cardReference").value(creditCard.cardReference()));
        mockMvc.perform(get(base + "/credit-accounts/{accountNumber}", creditCard.creditAccountNumber()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(creditCard.creditAccountNumber()))
                .andExpect(jsonPath("$.creditLimit").value(150000.00));
        mockMvc.perform(get(base + "/loans/{loanReference}", loan.getLoanReference()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loanReference").value(loan.getLoanReference()));

        assertThat(adminEvents()).extracting(AdminAuditEvent::getEventType, AdminAuditEvent::getTargetType, AdminAuditEvent::getTargetReference)
                .containsExactly(
                        tuple(AuditEventType.RECORD_VIEWED, AuditTargetType.ACCOUNT, account.getAccountNumber()),
                        tuple(AuditEventType.RECORD_VIEWED, AuditTargetType.DEBIT_CARD, "2".repeat(32)),
                        tuple(AuditEventType.RECORD_VIEWED, AuditTargetType.CREDIT_CARD, creditCard.cardReference()),
                        tuple(AuditEventType.RECORD_VIEWED, AuditTargetType.CREDIT_ACCOUNT, creditCard.creditAccountNumber()),
                        tuple(AuditEventType.RECORD_VIEWED, AuditTargetType.LOAN, loan.getLoanReference())
                );
    }

    @Test
    void openingAStatementAndItsLinesIsRecordedWithTheStatement() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));
        issueAndActivateCreditCard(CurrencyCode.TRY, "3".repeat(32));
        mutableClock.setInstant(Instant.parse("2026-02-15T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();
        String statementReference = creditStatementRepository.findAll().getFirst().getStatementReference();
        String statement = "/api/admin/customers/" + customer.getCustomerReference() + "/credit-statements/" + statementReference;

        mockMvc.perform(get(statement).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statementReference").value(statementReference));
        mockMvc.perform(get(statement + "/lines").with(ADMIN))
                .andExpect(status().isOk());

        List<AdminAuditEvent> events = adminEvents();
        assertThat(events).extracting(AdminAuditEvent::getEventType, AdminAuditEvent::getTargetType, AdminAuditEvent::getTargetReference)
                .containsExactly(
                        tuple(AuditEventType.RECORD_VIEWED, AuditTargetType.CREDIT_STATEMENT, statementReference),
                        tuple(AuditEventType.RECORDS_SEARCHED, AuditTargetType.TRANSACTION, null)
                );
        assertThat(events.getFirst().getDetails()).isNull();
        assertThat(objectMapper.readTree(events.getLast().getDetails()))
                .isEqualTo(objectMapper.readTree("{\"statementReference\": \"" + statementReference + "\"}"));
    }

    @Test
    void anotherCustomersRecordIsNotFoundAndRecordsNothing() throws Exception {
        Account otherAccount = savedMerchantAccount("other@example.com", "98765432109876", "9".repeat(32), CurrencyCode.TRY);

        mockMvc.perform(get("/api/admin/customers/{customerReference}/accounts/{accountNumber}",
                        customer.getCustomerReference(), otherAccount.getAccountNumber()).with(ADMIN))
                .andExpect(status().isNotFound());

        assertThat(adminEvents()).isEmpty();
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

    // The card fixture applies for its card and approves it, which this test isn't about
    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(event -> event.getTargetType() != AuditTargetType.APPLICATION)
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
