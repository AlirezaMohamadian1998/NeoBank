package com.neobank.neobank.credithistory;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.audit.AdminAuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.collection.LoanCollectionJob;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class CreditHistoryIntegrationTest extends TransactionApiIntegrationTestSupport {

    private static final RequestPostProcessor ADMIN = user("admin:admin@neobank.test").roles("ADMIN");

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    @Autowired
    private CreditStatementService creditStatementService;

    @Autowired
    private LedgerPostingService ledgerPostingService;

    @Autowired
    private ReferenceGenerator referenceGenerator;

    private CreditAccount creditAccount;

    @BeforeEach
    void setUpIncomeAccounts() {
        for(CurrencyCode currency : new CurrencyCode[]{CurrencyCode.TRY, CurrencyCode.USD}) {
            for(InternalAccountPurpose purpose : new InternalAccountPurpose[]{InternalAccountPurpose.INTEREST_INCOME, InternalAccountPurpose.FEE_INCOME}) {
                internalAccountRepository.save(InternalAccount.createNew(
                        purpose,
                        LedgerAccount.createNew(referenceGenerator.generate(), LedgerAccountType.INCOME, currency, null, null)
                ));
            }
        }

        mutableClock.setInstant(Instant.parse("2026-01-15T10:00:00Z"));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void aLoanCountsItsLateAndOverdueInstallmentsAndTheirCharges() throws Exception {
        Account repaymentAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        String loanReference = takeLoan(new LoanApplicationRequest(
                new BigDecimal("20000.00"),
                6,
                account.getAccountNumber(),
                repaymentAccount.getAccountNumber()
        ), IDEMPOTENCY_KEY);

        collectAt("2026-02-15T00:30:00Z");
        creditAndSave(repaymentAccount, new BigDecimal("10000.00"));
        collectAt("2026-02-21T00:30:00Z");
        collectAt("2026-03-15T00:30:00Z");
        collectAt("2026-04-15T00:30:00Z");
        mutableClock.setInstant(Instant.parse("2026-04-20T10:00:00Z"));

        creditHistory()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loans.length()").value(1))
                .andExpect(jsonPath("$.loans[0].loanReference").value(loanReference))
                .andExpect(jsonPath("$.loans[0].currency").value("TRY"))
                .andExpect(jsonPath("$.loans[0].principal").value(20000.00))
                .andExpect(jsonPath("$.loans[0].termMonths").value(6))
                .andExpect(jsonPath("$.loans[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.loans[0].disbursedOn").value("2026-01-15"))
                .andExpect(jsonPath("$.loans[0].installmentsPaid").value(2))
                .andExpect(jsonPath("$.loans[0].lateInstallments").value(2))
                .andExpect(jsonPath("$.loans[0].overdueInstallments").value(1))
                .andExpect(jsonPath("$.loans[0].daysPastDue").value(5))
                .andExpect(jsonPath("$.loans[0].lateFees").value(1))
                .andExpect(jsonPath("$.loans[0].penaltyInterestCharges").value(1))
                .andExpect(jsonPath("$.creditAccounts.length()").value(0));

        mockMvc.perform(get("/api/admin/customers/{customerReference}/loans/{loanReference}/installments",
                        customer.getCustomerReference(), loanReference).with(ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].paidOn").value("2026-02-21"))
                .andExpect(jsonPath("$.content[0].daysLate").value(6))
                .andExpect(jsonPath("$.content[1].daysLate").value(0))
                .andExpect(jsonPath("$.content[2].paidOn").doesNotExist())
                .andExpect(jsonPath("$.content[2].daysLate").value(5))
                .andExpect(jsonPath("$.content[3].daysLate").doesNotExist());
    }

    @Test
    void aLoanWithNothingOverdueLeavesOutTheOldestOverdueDueDate() throws Exception {
        takeLoan(new LoanApplicationRequest(
                new BigDecimal("20000.00"),
                6,
                account.getAccountNumber(),
                account.getAccountNumber()
        ), IDEMPOTENCY_KEY);

        creditHistory()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loans[0].installmentsPaid").value(0))
                .andExpect(jsonPath("$.loans[0].lateInstallments").value(0))
                .andExpect(jsonPath("$.loans[0].overdueInstallments").value(0))
                .andExpect(jsonPath("$.loans[0].daysPastDue").doesNotExist());
    }

    @Test
    void aCreditAccountCountsItsStatementsByPaymentOutcome() throws Exception {
        openCreditAccount();
        post(TransactionType.CARD_PURCHASE, EntryDirection.DEBIT, "600.00", "2026-01-20T10:00:00Z");
        closeCyclesAt("2026-02-15T00:15:00Z");
        post(TransactionType.CREDIT_CARD_REPAYMENT, EntryDirection.CREDIT, "100.00", "2026-03-01T10:00:00Z");
        closeCyclesAt("2026-03-15T00:15:00Z");
        closeCyclesAt("2026-04-15T00:15:00Z");
        mutableClock.setInstant(Instant.parse("2026-04-20T10:00:00Z"));

        creditHistory()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loans.length()").value(0))
                .andExpect(jsonPath("$.creditAccounts.length()").value(1))
                .andExpect(jsonPath("$.creditAccounts[0].creditAccountNumber").value(creditAccount.getAccountNumber()))
                .andExpect(jsonPath("$.creditAccounts[0].currency").value("USD"))
                .andExpect(jsonPath("$.creditAccounts[0].creditLimit").value(5000.00))
                .andExpect(jsonPath("$.creditAccounts[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.creditAccounts[0].openedOn").value("2026-01-15"))
                .andExpect(jsonPath("$.creditAccounts[0].statementCount").value(3))
                .andExpect(jsonPath("$.creditAccounts[0].statementsPaidInFull").value(0))
                .andExpect(jsonPath("$.creditAccounts[0].statementsPartiallyPaid").value(1))
                .andExpect(jsonPath("$.creditAccounts[0].statementsMissed").value(1))
                .andExpect(jsonPath("$.creditAccounts[0].statementsOpen").value(1));

        BigDecimal owed = transactionTemplate.execute(status -> creditAccountRepository.findById(creditAccount.getId()).orElseThrow()
                .getLedgerAccount().getBalance());
        creditHistory()
                .andExpect(jsonPath("$.creditAccounts[0].owed").value(owed.doubleValue()))
                .andExpect(jsonPath("$.creditAccounts[0].availableCredit").value(new BigDecimal("5000.00").subtract(owed).doubleValue()));
    }

    @Test
    void onlyRepaymentsFromTheStatementDateThroughTheDueDateCount() throws Exception {
        openCreditAccount();
        post(TransactionType.CARD_PURCHASE, EntryDirection.DEBIT, "600.00", "2026-01-20T10:00:00Z");
        closeCyclesAt("2026-02-15T00:15:00Z");
        post(TransactionType.CREDIT_CARD_REPAYMENT, EntryDirection.CREDIT, "600.00", "2026-03-13T00:00:00Z");
        mutableClock.setInstant(Instant.parse("2026-03-14T10:00:00Z"));

        creditHistory()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creditAccounts[0].statementsPaidInFull").value(0))
                .andExpect(jsonPath("$.creditAccounts[0].statementsMissed").value(1));
    }

    @Test
    void aStatementRepaidInFullByItsDueDateIsPaidInFullAndOneWithACreditBalanceToo() throws Exception {
        openCreditAccount();
        post(TransactionType.CARD_PURCHASE, EntryDirection.DEBIT, "600.00", "2026-01-20T10:00:00Z");
        closeCyclesAt("2026-02-15T00:15:00Z");
        post(TransactionType.CREDIT_CARD_REPAYMENT, EntryDirection.CREDIT, "650.00", "2026-03-12T23:59:59Z");
        closeCyclesAt("2026-03-15T00:15:00Z");

        creditHistory()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creditAccounts[0].owed").value(0.00))
                .andExpect(jsonPath("$.creditAccounts[0].availableCredit").value(5050.00))
                .andExpect(jsonPath("$.creditAccounts[0].statementCount").value(2))
                .andExpect(jsonPath("$.creditAccounts[0].statementsPaidInFull").value(2))
                .andExpect(jsonPath("$.creditAccounts[0].statementsOpen").value(0));
    }

    @Test
    void readingTheCreditHistoryIsRecordedAsAViewOfTheCustomer() throws Exception {
        creditHistory()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loans.length()").value(0))
                .andExpect(jsonPath("$.creditAccounts.length()").value(0));

        AdminAuditEvent view = (AdminAuditEvent) auditEventRepository.findAll().getFirst();
        assertThat(view.getEventType()).isEqualTo(AuditEventType.RECORD_VIEWED);
        assertThat(view.getTargetType()).isEqualTo(AuditTargetType.CREDIT_HISTORY);
        assertThat(view.getTargetReference()).isEqualTo(customer.getCustomerReference());
        assertThat(view.getSubjectCustomer().getId()).isEqualTo(customer.getId());
    }

    @Test
    void anUnknownCustomerIsNotFoundAndNotRecorded() throws Exception {
        mockMvc.perform(get("/api/admin/customers/{customerReference}/credit-history", "f".repeat(32)).with(ADMIN))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/customers/{customerReference}/credit-history", "not-a-reference").with(ADMIN))
                .andExpect(status().isBadRequest());

        assertThat(auditEventRepository.count()).isZero();
    }

    private ResultActions creditHistory() throws Exception {
        return mockMvc.perform(get("/api/admin/customers/{customerReference}/credit-history", customer.getCustomerReference()).with(ADMIN));
    }

    private void collectAt(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
        loanCollectionJob.collectDueInstallments();
    }

    private void openCreditAccount() {
        creditAccount = creditAccountRepository.save(CreditAccount.createNew(
                "55".repeat(7),
                "5".repeat(32),
                customer,
                CurrencyCode.USD,
                new BigDecimal("5000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        ));
    }

    private void post(TransactionType type, EntryDirection creditAccountDirection, String amount, String at) {
        mutableClock.setInstant(Instant.parse(at));

        transactionTemplate.executeWithoutResult(status -> {
            LedgerAccount creditAccountLedger = ledgerAccountRepository.findById(creditAccount.getLedgerAccount().getId()).orElseThrow();
            LedgerAccount settlementLedger = ledgerAccountRepository.findById(internalAccountUSD.getLedgerAccount().getId()).orElseThrow();
            EntryDirection settlementDirection = creditAccountDirection == EntryDirection.DEBIT ? EntryDirection.CREDIT : EntryDirection.DEBIT;

            BankTransaction transaction = BankTransaction.createNew(new BigDecimal(amount), CurrencyCode.USD, type, referenceGenerator.generate(), null);
            ledgerPostingService.post(transaction, creditAccountLedger, creditAccountDirection, new BigDecimal(amount));
            ledgerPostingService.post(transaction, settlementLedger, settlementDirection, new BigDecimal(amount));
            transaction.complete();
            bankTransactionRepository.save(transaction);
        });
    }

    private void closeCyclesAt(String at) {
        Instant instant = Instant.parse(at);
        mutableClock.setInstant(instant);
        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), LocalDate.ofInstant(instant, ZoneOffset.UTC));
    }
}
