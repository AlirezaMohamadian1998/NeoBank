package com.neobank.neobank.admin;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminFinanceIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    private Customer otherCustomer;
    private Account otherAccount;

    @BeforeEach
    void saveOtherCustomer() {
        otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        otherAccount = accountRepository.save(TestFixtures.currentAccount("12345678900988", "c".repeat(32), otherCustomer, CurrencyCode.TRY));
    }

    @Test
    void theListShowsEveryTransactionNewestFirstAndFiltersByCustomer() throws Exception {
        deposit(account.getAccountNumber(), new DepositRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        deposit(otherAccount.getAccountNumber(), new DepositRequest(new BigDecimal("50.00"), null, CurrencyCode.TRY, null), "2".repeat(32), otherCustomer.getEmail())
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/admin/transactions").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].requestedAmount").value(50.00))
                .andExpect(jsonPath("$.content[1].requestedAmount").value(100.00));
        mockMvc.perform(get("/api/admin/transactions").param("customerReference", customer.getCustomerReference()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].transactionType").value("DEPOSIT"));
        mockMvc.perform(get("/api/admin/transactions").param("type", "TRANSFER").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
        Customer customerWithoutAccounts = customerRepository.save(TestFixtures.customer("empty@example.com"));
        mockMvc.perform(get("/api/admin/transactions").param("customerReference", customerWithoutAccounts.getCustomerReference()).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));

        List<AdminAuditEvent> events = adminEvents();
        assertThat(events).extracting(AdminAuditEvent::getEventType).containsOnly(AuditEventType.RECORDS_SEARCHED);
        assertThat(events.getFirst().getSubjectCustomer()).isNull();
        assertThat(events.get(1).getSubjectCustomer().getId()).isEqualTo(customer.getId());
        assertThat(objectMapper.readTree(events.get(2).getDetails()).get("type").asString()).isEqualTo("TRANSFER");
    }

    @Test
    void theDetailShowsEveryLegWithItsOwnerIncludingTheBanksOwn() throws Exception {
        deposit(account.getAccountNumber(), new DepositRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        String reference = bankTransactionRepository.findAll().getFirst().getReference();

        mockMvc.perform(get("/api/admin/transactions/{reference}", reference).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[?(@.accountNumber == '%s')].customerReference", account.getAccountNumber())
                        .value(customer.getCustomerReference()))
                .andExpect(jsonPath("$.entries[?(@.internalAccountPurpose == 'SETTLEMENT')].accountNumber").value((Object) null));

        assertThat(adminEvents()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.RECORD_VIEWED);
            assertThat(event.getTargetType()).isEqualTo(AuditTargetType.TRANSACTION);
            assertThat(event.getTargetReference()).isEqualTo(reference);
            assertThat(event.getSubjectCustomer().getId()).isEqualTo(customer.getId());
        });
    }

    @Test
    void viewingATransferBetweenTwoCustomersRecordsAViewForEach() throws Exception {
        creditAndSave(account, new BigDecimal("100.00"));
        transfer(account.getAccountNumber(), new TransferRequest(new BigDecimal("10.00"), otherAccount.getAccountNumber(), null, CurrencyCode.TRY, null),
                "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        BankTransaction transfer = bankTransactionRepository.findAll().stream()
                .filter(transaction -> transaction.getTransactionType() == TransactionType.TRANSFER)
                .findFirst().orElseThrow();

        mockMvc.perform(get("/api/admin/transactions/{reference}", transfer.getReference()).with(ADMIN))
                .andExpect(status().isOk());

        assertThat(adminEvents()).extracting(event -> event.getSubjectCustomer().getId())
                .containsExactlyInAnyOrder(customer.getId(), otherCustomer.getId());
    }

    @Test
    void aMissingTransactionOrCustomerIsNotFoundAndRecordsNothing() throws Exception {
        mockMvc.perform(get("/api/admin/transactions/{reference}", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/transactions").param("customerReference", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());

        assertThat(adminEvents()).isEmpty();
    }

    @Test
    void aCustomerCannotListEveryTransaction() throws Exception {
        mockMvc.perform(get("/api/admin/transactions").with(user(customer.getEmail())))
                .andExpect(status().isForbidden());
    }

    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
