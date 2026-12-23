package com.neobank.neobank.cashflow;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class CashFlowIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Autowired
    private MutableClock mutableClock;

    private Account savingsAccount;

    private Account otherCustomersAccount;

    @BeforeEach
    void openMoreAccounts() {
        savingsAccount = accountRepository.save(Account.createNew(
                "12345678900988", "c".repeat(32), "Savings", AccountType.SAVINGS, customer, CurrencyCode.TRY));
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        otherCustomersAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), otherCustomer, CurrencyCode.TRY));
        jdbcTemplate.update("UPDATE accounts SET created_at = '2025-01-01T00:00:00Z'");
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void eachMonthShowsTheMoneyInAndOutExceptTransfersBetweenTheCustomersOwnAccounts() throws Exception {
        at("2025-02-15T10:00:00Z");
        deposit(account.getAccountNumber(), depositOf("50.00"), "1".repeat(32), customer.getEmail()).andExpect(status().isCreated());
        at("2026-01-05T10:00:00Z");
        deposit(account.getAccountNumber(), depositOf("1000.00"), "2".repeat(32), customer.getEmail()).andExpect(status().isCreated());
        at("2026-02-10T10:00:00Z");
        transfer(account.getAccountNumber(), transferOf("300.00", savingsAccount), "3".repeat(32), customer.getEmail()).andExpect(status().isCreated());
        at("2026-02-12T10:00:00Z");
        transfer(account.getAccountNumber(), transferOf("200.00", otherCustomersAccount), "4".repeat(32), customer.getEmail()).andExpect(status().isCreated());
        at("2026-03-05T10:00:00Z");
        withdraw(account.getAccountNumber(), new WithdrawalRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null), "5".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        at("2026-03-10T10:00:00Z");

        cashFlow()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.accountNumber == '%s')].balance".formatted(account.getAccountNumber())).value(450.00))
                .andExpect(jsonPath("$[?(@.accountNumber == '%s')].accountType".formatted(savingsAccount.getAccountNumber())).value("SAVINGS"))
                .andExpect(jsonPath("$[?(@.accountNumber == '%s')].balance".formatted(savingsAccount.getAccountNumber())).value(300.00))
                .andExpect(jsonPath("$[0].months.length()").value(13))
                .andExpect(jsonPath("$[0].months[0].month").value("2025-03"))
                .andExpect(jsonPath("$[0].months[12].month").value("2026-03"));

        String current = "$[?(@.accountNumber == '%s')]".formatted(account.getAccountNumber());
        cashFlow()
                .andExpect(jsonPath(current + ".months[0].moneyIn").value(0.00))
                .andExpect(jsonPath(current + ".months[10].moneyIn").value(1000.00))
                .andExpect(jsonPath(current + ".months[10].moneyOut").value(0.00))
                .andExpect(jsonPath(current + ".months[11].moneyIn").value(0.00))
                .andExpect(jsonPath(current + ".months[11].moneyOut").value(200.00))
                .andExpect(jsonPath(current + ".months[12].moneyOut").value(100.00));

        String savings = "$[?(@.accountNumber == '%s')]".formatted(savingsAccount.getAccountNumber());
        cashFlow()
                .andExpect(jsonPath(savings + ".months[11].moneyIn").value(0.00))
                .andExpect(jsonPath(savings + ".months[11].moneyOut").value(0.00));
    }

    @Test
    void monthsAreCalendarMonthsInUtc() throws Exception {
        at("2026-01-31T23:30:00Z");
        deposit(account.getAccountNumber(), depositOf("70.00"), "1".repeat(32), customer.getEmail()).andExpect(status().isCreated());
        at("2026-02-01T00:30:00Z");
        deposit(account.getAccountNumber(), depositOf("30.00"), "2".repeat(32), customer.getEmail()).andExpect(status().isCreated());

        String current = "$[?(@.accountNumber == '%s')]".formatted(account.getAccountNumber());
        cashFlow()
                .andExpect(status().isOk())
                .andExpect(jsonPath(current + ".months[11].month").value("2026-01"))
                .andExpect(jsonPath(current + ".months[11].moneyIn").value(70.00))
                .andExpect(jsonPath(current + ".months[12].month").value("2026-02"))
                .andExpect(jsonPath(current + ".months[12].moneyIn").value(30.00));
    }

    @Test
    void anAccountOpenedDuringTheYearStartsAtItsOpeningMonthInUtc() throws Exception {
        jdbcTemplate.update("UPDATE accounts SET created_at = '2026-01-31T23:30:00Z' WHERE id = ?", account.getId());
        jdbcTemplate.update("UPDATE accounts SET created_at = '2026-03-01T00:00:00Z' WHERE id = ?", savingsAccount.getId());
        at("2026-02-05T10:00:00Z");
        deposit(account.getAccountNumber(), depositOf("70.00"), "1".repeat(32), customer.getEmail()).andExpect(status().isCreated());
        at("2026-03-10T10:00:00Z");

        String current = "$[?(@.accountNumber == '%s')]".formatted(account.getAccountNumber());
        String savings = "$[?(@.accountNumber == '%s')]".formatted(savingsAccount.getAccountNumber());
        cashFlow()
                .andExpect(status().isOk())
                .andExpect(jsonPath(current + ".months[*].month").value(contains("2026-01", "2026-02", "2026-03")))
                .andExpect(jsonPath(current + ".months[*].moneyIn").value(contains(0.00, 70.00, 0.00)))
                .andExpect(jsonPath(savings + ".months[*].month").value(contains("2026-03")));
    }

    @Test
    void readingTheCashFlowIsRecordedAsAViewOfTheCustomer() throws Exception {
        cashFlow().andExpect(status().isOk());

        AdminAuditEvent view = (AdminAuditEvent) auditEventRepository.findAll().getFirst();
        assertThat(view.getEventType()).isEqualTo(AuditEventType.RECORD_VIEWED);
        assertThat(view.getTargetType()).isEqualTo(AuditTargetType.CASH_FLOW);
        assertThat(view.getTargetReference()).isEqualTo(customer.getCustomerReference());
        assertThat(view.getSubjectCustomer().getId()).isEqualTo(customer.getId());
    }

    @Test
    void anUnknownCustomerIsNotFoundAndNotRecorded() throws Exception {
        mockMvc.perform(get("/api/admin/customers/{customerReference}/cash-flow", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());

        assertThat(auditEventRepository.count()).isZero();
    }

    private ResultActions cashFlow() throws Exception {
        return mockMvc.perform(get("/api/admin/customers/{customerReference}/cash-flow", customer.getCustomerReference()).with(ADMIN));
    }

    private void at(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
    }

    private static DepositRequest depositOf(String amount) {
        return new DepositRequest(new BigDecimal(amount), null, CurrencyCode.TRY, null);
    }

    private static TransferRequest transferOf(String amount, Account destination) {
        return new TransferRequest(new BigDecimal(amount), destination.getAccountNumber(), null, CurrencyCode.TRY, null);
    }
}
