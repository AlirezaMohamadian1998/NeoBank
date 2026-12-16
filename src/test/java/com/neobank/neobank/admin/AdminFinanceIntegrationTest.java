package com.neobank.neobank.admin;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminFinanceIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Autowired
    private LedgerPostingService ledgerPostingService;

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

    @Test
    void theBanksOwnAccountsAreListedWithTheirProjectedBalance() throws Exception {
        mockMvc.perform(get("/api/admin/internal-accounts").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.purpose == 'SETTLEMENT' && @.currency == 'TRY')].projectedBalance").value(10000.00));

        assertThat(adminEvents()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.RECORDS_SEARCHED);
            assertThat(event.getTargetType()).isEqualTo(AuditTargetType.INTERNAL_ACCOUNT);
        });
    }

    @Test
    void anInternalAccountsPostingsAreListedNewestFirst() throws Exception {
        deposit(account.getAccountNumber(), new DepositRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        withdraw(account.getAccountNumber(), new WithdrawalRequest(new BigDecimal("40.00"), null, CurrencyCode.TRY, null), "2".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/admin/internal-accounts/SETTLEMENT/TRY/entries").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].transactionType").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[1].transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.content[1].direction").value("DEBIT"));
        mockMvc.perform(get("/api/admin/internal-accounts/FEE_INCOME/USD/entries").with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));

        assertThat(objectMapper.readTree(adminEvents().getFirst().getDetails()).get("purpose").asString()).isEqualTo("SETTLEMENT");
    }

    @Test
    void theMoneySummarySumsMoneyInAndOutAndTheBanksIncomeForEveryCurrency() throws Exception {
        deposit(account.getAccountNumber(), new DepositRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        withdraw(account.getAccountNumber(), new WithdrawalRequest(new BigDecimal("40.00"), null, CurrencyCode.TRY, null), "2".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());
        InternalAccount feeIncome = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME, LedgerAccount.createNew("d".repeat(32), LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)));
        InternalAccount interestExpense = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_EXPENSE, LedgerAccount.createNew("e".repeat(32), LedgerAccountType.EXPENSE, CurrencyCode.TRY, null, null)));
        transactionTemplate.executeWithoutResult(status -> {
            BankTransaction charges = BankTransaction.createNew(new BigDecimal("30.00"), CurrencyCode.TRY, TransactionType.LOAN_LATE_FEE, "f".repeat(32), null);
            ledgerPostingService.postInternal(charges, feeIncome, EntryDirection.CREDIT, new BigDecimal("30.00"));
            ledgerPostingService.postInternal(charges, feeIncome, EntryDirection.DEBIT, new BigDecimal("5.00"));
            ledgerPostingService.postInternal(charges, interestExpense, EntryDirection.DEBIT, new BigDecimal("10.00"));
            bankTransactionRepository.save(charges);
        });
        Instant now = Instant.now();

        mockMvc.perform(get("/api/admin/money-summary")
                        .param("from", now.minus(1, ChronoUnit.DAYS).toString())
                        .param("to", now.plus(1, ChronoUnit.DAYS).toString())
                        .with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(CurrencyCode.values().length))
                .andExpect(jsonPath("$[?(@.currency == 'TRY')].moneyIn").value(100.00))
                .andExpect(jsonPath("$[?(@.currency == 'TRY')].moneyOut").value(40.00))
                .andExpect(jsonPath("$[?(@.currency == 'TRY')].interestIncome").value(0))
                .andExpect(jsonPath("$[?(@.currency == 'TRY')].feeIncome").value(25.00))
                .andExpect(jsonPath("$[?(@.currency == 'TRY')].interestExpense").value(10.00))
                .andExpect(jsonPath("$[?(@.currency == 'TRY')].netIncome").value(15.00))
                .andExpect(jsonPath("$[?(@.currency == 'USD')].moneyIn").value(0))
                .andExpect(jsonPath("$[?(@.currency == 'USD')].netIncome").value(0));
        mockMvc.perform(get("/api/admin/money-summary")
                        .param("from", now.plus(1, ChronoUnit.DAYS).toString())
                        .param("to", now.plus(2, ChronoUnit.DAYS).toString())
                        .with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(CurrencyCode.values().length))
                .andExpect(jsonPath("$[?(@.currency == 'TRY')].moneyIn").value(0));

        assertThat(adminEvents().getFirst()).satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.RECORD_VIEWED);
            assertThat(event.getTargetType()).isEqualTo(AuditTargetType.MONEY_SUMMARY);
        });
    }

    private List<AdminAuditEvent> adminEvents() {
        return auditEventRepository.findAll(Sort.by("id")).stream()
                .filter(AdminAuditEvent.class::isInstance)
                .map(AdminAuditEvent.class::cast)
                .toList();
    }
}
