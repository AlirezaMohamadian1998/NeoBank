package com.neobank.neobank.creditaccount.payoff;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.application.ApplicationNotPendingException;
import com.neobank.neobank.application.ApplicationService;
import com.neobank.neobank.audit.AuditEvent;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountPaymentService;
import com.neobank.neobank.creditaccount.dto.CreditLimitIncreaseRequest;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingRequest;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingResponse;
import com.neobank.neobank.creditaccount.payoff.dto.PayoffQuoteResponse;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementJob;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.fx.ProviderRateCache;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.oneOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class CreditAccountClosingIntegrationTest extends CardIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CreditStatementJob creditStatementJob;

    @MockitoSpyBean
    private LedgerPostingService ledgerPostingService;

    @MockitoBean
    private ProviderRateCache providerRateCache;

    @Autowired
    private FxRateService fxRateService;

    @MockitoSpyBean
    private CreditStatementService creditStatementService;

    @Autowired
    private CreditAccountClosingService creditAccountClosingService;

    @Autowired
    private ApplicationService applicationService;

    @BeforeEach
    void setUpIncomeAccounts() {
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("4f1e2b7c8a9d40e6b3c5d7e9f0a1b2c3", LedgerAccountType.INCOME, CurrencyCode.TRY, null, null)
        ));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void quoteInTheFirstCycleHasNoInterestAndExpiresAtMidnight() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        assertThat(quote.quoteId()).isNotBlank();
        assertThat(quote.creditAccountNumber()).isEqualTo(issued.creditAccountNumber());
        assertThat(quote.currency()).isEqualTo(CurrencyCode.TRY);
        assertThat(quote.balance()).isEqualByComparingTo("600.00");
        assertThat(quote.accruedInterest()).isEqualByComparingTo("0.00");
        assertThat(quote.payoffAmount()).isEqualByComparingTo("600.00");
        assertThat(quote.expiresAt()).isEqualTo(Instant.parse("2026-01-26T00:00:00Z"));
        assertThat(statements()).isEmpty();
    }

    @Test
    void quoteWithoutGraceWritesTheDueStatementFirstAndChargesInterestThroughToday() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        mutableClock.setInstant(Instant.parse("2026-02-15T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        mutableClock.setInstant(Instant.parse("2026-03-13T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-03-20T10:00:00Z");

        List<CreditStatement> statements = statements();

        assertThat(statements).extracting(CreditStatement::getStatementDate)
                .containsExactly(LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 15));
        assertThat(quote.balance()).isEqualByComparingTo(statements.getLast().getClosingBalance());
        assertThat(quote.accruedInterest()).isPositive();
        assertThat(quote.payoffAmount()).isEqualByComparingTo(quote.balance().add(quote.accruedInterest()));
    }

    @Test
    void quoteChargesAMissedLateFeeFirst() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        mutableClock.setInstant(Instant.parse("2026-02-15T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-03-20T10:00:00Z");

        List<CreditStatement> statements = statements();

        assertThat(statements.getFirst().getLateFeeTransaction()).isNotNull();
        assertThat(quote.balance()).isEqualByComparingTo(statements.getLast().getClosingBalance().add(new BigDecimal("600.00")));
    }

    @Test
    void versionConflictWhileClosingCyclesForAQuoteIsRetried() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        mutableClock.setInstant(Instant.parse("2026-02-15T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        LedgerPostingService ledgerPostingServiceSpy = AopTestUtils.getUltimateTargetObject(ledgerPostingService);

        doThrow(new ObjectOptimisticLockingFailureException(LedgerAccount.class, 1L))
                .doCallRealMethod()
                .when(ledgerPostingServiceSpy)
                .post(any(), any(), any(EntryDirection.class), any());

        quotePayoff(issued.creditAccountNumber(), "2026-03-20T10:00:00Z");

        assertThat(statements()).extracting(CreditStatement::getStatementDate)
                .containsExactly(LocalDate.of(2026, 2, 15), LocalDate.of(2026, 3, 15));
    }

    @Test
    void quoteBeforeTheDueDateOfAnUnpaidStatementWaivesInterest() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        mutableClock.setInstant(Instant.parse("2026-02-15T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-03-01T10:00:00Z");

        assertThat(quote.accruedInterest()).isEqualByComparingTo("0.00");
        assertThat(quote.payoffAmount()).isEqualByComparingTo("600.00");
    }

    @Test
    void quoteWithACreditBalanceIsNegative() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");

        giveCreditBalance(issued.cardReference(), "250.00");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        assertThat(quote.balance()).isEqualByComparingTo("-250.00");
        assertThat(quote.payoffAmount()).isEqualByComparingTo("-250.00");
    }

    @Test
    void customerCannotQuoteAnotherCustomersCreditAccount() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");

        mockMvc.perform(post("/api/credit-accounts/{accountNumber}/payoff-quotes", issued.creditAccountNumber())
                        .with(user("other@example.com")).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Credit account not found"));
    }

    @Test
    void closingInTheFirstCycleChargesNoInterestAndPaysOffTheBalance() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        CreditAccountClosingResponse closing = closed(closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:00:00Z"));

        assertThat(closing.creditAccountNumber()).isEqualTo(issued.creditAccountNumber());
        assertThat(closing.payoffAccountNumber()).isEqualTo(account.getAccountNumber());
        assertThat(closing.interestCharged()).isEqualByComparingTo("0.00");
        assertThat(closing.closedAt()).isEqualTo(Instant.parse("2026-01-25T11:00:00Z"));

        CreditStatement closingStatement = statements().getLast();

        assertThat(closingStatement.getStatementReference()).isEqualTo(closing.closingStatementReference());
        assertThat(closingStatement.getPeriodStart()).isEqualTo(LocalDate.of(2026, 1, 15));
        assertThat(closingStatement.getStatementDate()).isEqualTo(LocalDate.of(2026, 1, 26));
        assertThat(closingStatement.getOpeningBalance()).isEqualByComparingTo("0.00");
        assertThat(closingStatement.getClosingBalance()).isEqualByComparingTo("0.00");
        assertThat(closingStatement.getMinimumPayment()).isEqualByComparingTo("0.00");
        assertLinesAddUpToClosingBalance(closingStatement);

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("0.00");
        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
        assertThat(cardLedger(issued.cardReference()).getClosedAt()).isEqualTo(Instant.parse("2026-01-25T11:00:00Z"));
        assertThat(auditEventRepository.findAll(Sort.by("id")).getLast()).satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.CREDIT_ACCOUNT_CLOSED);
            assertThat(event.getTargetType()).isEqualTo(AuditTargetType.CREDIT_ACCOUNT);
            assertThat(event.getTargetReference()).isEqualTo(issued.creditAccountNumber());
        });

        mockMvc.perform(get("/api/credit-cards/{cardReference}", issued.cardReference())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", issued.creditAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0.00));

        mutableClock.setInstant(Instant.parse("2026-02-15T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        assertThat(statements()).hasSize(1);
    }

    @Test
    void closingClosesEveryCardOnTheAccountIncludingAReplacedBlockedCard() throws Exception {
        CreditCardRetrieveResponse original = issueAndActivateCreditCard("2026-01-15T10:00:00Z");

        mockMvc.perform(patch("/api/credit-cards/{cardReference}/status/BLOCKED", original.cardReference())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        String replacementReference = objectMapper.readTree(
                mockMvc.perform(post("/api/credit-cards/{cardReference}/replacement", original.cardReference())
                                .header("Idempotency-Key", "2".repeat(32))
                                .with(user(customer.getEmail())).with(csrf()))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).get("cardReference").asString();

        mockMvc.perform(patch("/api/credit-cards/{cardReference}/status/ACTIVE", replacementReference)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        PayoffQuoteResponse quote = quotePayoff(original.creditAccountNumber(), "2026-01-25T10:00:00Z");
        closeAccount(original.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/credit-accounts/{accountNumber}", original.creditAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedAt").value("2026-01-25T11:00:00Z"))
                .andExpect(jsonPath("$.cards.length()").value(2))
                .andExpect(jsonPath("$.cards[0].cardReference").value(replacementReference))
                .andExpect(jsonPath("$.cards[0].status").value("CLOSED"))
                .andExpect(jsonPath("$.cards[1].cardReference").value(original.cardReference()))
                .andExpect(jsonPath("$.cards[1].status").value("CLOSED"));
    }

    @Test
    void closingCancelsAPendingCreditLimitIncrease() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        String increase = objectMapper.readTree(mockMvc.perform(post("/api/credit-accounts/{accountNumber}/credit-limit-increases", issued.creditAccountNumber())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditLimitIncreaseRequest(new BigDecimal("200000.00"))))
                        .header("Idempotency-Key", "4".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("applicationReference").asString();
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/applications/{reference}", increase).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.decidedAt").value("2026-01-25T11:00:00Z"));
        assertThat(auditEventRepository.findAll())
                .filteredOn(event -> event.getEventType() == AuditEventType.APPLICATION_CANCELLED)
                .extracting(AuditEvent::getTargetReference)
                .containsExactly(increase);
    }

    @Test
    void approvingAnIncreaseWhileTheAccountClosesEndsInOneOutcomeDespiteTheDeadlock() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        String increase = objectMapper.readTree(mockMvc.perform(post("/api/credit-accounts/{accountNumber}/credit-limit-increases", issued.creditAccountNumber())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreditLimitIncreaseRequest(new BigDecimal("200000.00"))))
                        .header("Idempotency-Key", "4".repeat(32))
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("applicationReference").asString();
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        mutableClock.setInstant(Instant.parse("2026-01-25T11:00:00Z"));

        // Closing pauses holding the credit account lock, before its cancel of the increase is written. The approval
        // then locks the increase and waits for the credit account, so each waits for the other
        CountDownLatch closingHoldsTheCreditAccount = new CountDownLatch(1);
        AtomicBoolean paused = new AtomicBoolean();
        doAnswer(invocation -> {
            if(paused.compareAndSet(false, true)) {
                closingHoldsTheCreditAccount.countDown();
                Thread.sleep(1000);
            }

            return invocation.callRealMethod();
        }).when(creditStatementService).closeCyclesAndChargeLateFeesUpTo(any(), any());

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<?> closing = executor.submit(() -> creditAccountClosingService.close(
                    issued.creditAccountNumber(),
                    new CreditAccountClosingRequest(quote.quoteId(), account.getAccountNumber(), null),
                    "3".repeat(32),
                    customer.getEmail()
            ));
            Future<?> approval = executor.submit(() -> {
                closingHoldsTheCreditAccount.await();
                return applicationService.approveApplication("admin:admin@neobank.test", increase, new BigDecimal("200000.00"));
            });

            closing.get(30, TimeUnit.SECONDS);

            try {
                approval.get(30, TimeUnit.SECONDS);
            } catch(ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(ApplicationNotPendingException.class);
            }
        } finally {
            executor.shutdownNow();
        }

        Boolean creditAccountClosed = transactionTemplate.execute(status -> creditAccountRepository.findAll().getFirst().isClosed());
        assertThat(creditAccountClosed).isTrue();
        mockMvc.perform(get("/api/applications/{reference}", increase).with(user(customer.getEmail())))
                .andExpect(jsonPath("$.status").value(oneOf("CANCELLED", "APPROVED")));
    }

    @Test
    void closingWithoutGraceChargesTheQuotedInterest() throws Exception {
        Account payoffAccount = savedPayoffAccount("2000.00");

        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        mutableClock.setInstant(Instant.parse("2026-02-15T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        mutableClock.setInstant(Instant.parse("2026-03-13T00:15:00Z"));
        creditStatementJob.generateDueStatementsAndChargeLateFees();

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-03-20T10:00:00Z");

        CreditAccountClosingResponse closing = closed(closeAccount(issued.creditAccountNumber(), quote.quoteId(), payoffAccount, "3".repeat(32), "2026-03-20T11:00:00Z"));

        assertThat(closing.interestCharged()).isEqualByComparingTo(quote.accruedInterest());

        CreditStatement closingStatement = statements().getLast();

        assertThat(closingStatement.getPeriodStart()).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(closingStatement.getStatementDate()).isEqualTo(LocalDate.of(2026, 3, 21));
        assertThat(closingStatement.getInterestTransaction()).isNotNull();
        assertLinesAddUpToClosingBalance(closingStatement);

        assertThat(balanceOf(payoffAccount.getAccountNumber())).isEqualByComparingTo(new BigDecimal("2000.00").subtract(quote.payoffAmount()));
        assertThat(cardLedger(issued.cardReference()).getBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void closingWithACreditBalancePaysItOut() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        giveCreditBalance(issued.cardReference(), "250.00");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        closed(closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:00:00Z"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("250.00");
        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void accountWithPaymentsOnHoldCannotBeQuotedOrClosed() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        holdAndSave(cardLedger(issued.cardReference()), new BigDecimal("50.00"));

        mockMvc.perform(post("/api/credit-accounts/{accountNumber}/payoff-quotes", issued.creditAccountNumber())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Credit cards can't be closed while card payments are on hold"));

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit account has holds"))
                .andExpect(jsonPath("$.detail").value("Credit cards can't be closed while card payments are on hold"));

        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void closingIntoAnotherCurrencyNeedsAnFxLockAndTheSameCurrencyRefusesOne() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        Account usdAccount = savedUsdAccount("100.00");
        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        close(issued.creditAccountNumber(), new CreditAccountClosingRequest(quote.quoteId(), usdAccount.getAccountNumber(), null), "3".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Lock ID is required for cross-currency closing"));

        close(issued.creditAccountNumber(), new CreditAccountClosingRequest(quote.quoteId(), account.getAccountNumber(), lockId), "4".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Lock ID is not required for same currency closing"));

        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(balanceOf(usdAccount.getAccountNumber())).isEqualByComparingTo("100.00");
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("600.00");
    }

    @Test
    void closingIntoAnotherCurrencyPaysOffAtTheLockedRate() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        Account usdAccount = savedUsdAccount("100.00");
        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        closed(close(issued.creditAccountNumber(), new CreditAccountClosingRequest(quote.quoteId(), usdAccount.getAccountNumber(), lockId), "3".repeat(32), "2026-01-25T11:00:00Z"));

        assertThat(balanceOf(usdAccount.getAccountNumber())).isEqualByComparingTo("85.00");
        assertThat(cardLedger(issued.cardReference()).getBalance()).isEqualByComparingTo("0.00");
        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void closingWithACreditBalanceIntoAnotherCurrencyPaysItOutAtTheLockedRate() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        giveCreditBalance(issued.cardReference(), "250.00");
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        Account usdAccount = savedUsdAccount("10.00");
        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        closed(close(issued.creditAccountNumber(), new CreditAccountClosingRequest(quote.quoteId(), usdAccount.getAccountNumber(), lockId), "3".repeat(32), "2026-01-25T11:00:00Z"));

        assertThat(balanceOf(usdAccount.getAccountNumber())).isEqualByComparingTo("16.25");
        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void savingsAccountCannotPayOffAndCloseACreditAccount() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        Account savings = Account.createNew("55".repeat(7), "5".repeat(32), "savings", AccountType.SAVINGS, customer, CurrencyCode.TRY);
        savings.getLedgerAccount().credit(new BigDecimal("1000.00"));
        accountRepository.save(savings);

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), savings, "3".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Credit accounts can only be paid off and closed with a current account"));

        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(balanceOf(savings.getAccountNumber())).isEqualByComparingTo("1000.00");
    }

    @Test
    void frozenOrClosedPayoffAccountCannotCloseACreditAccountAndNothingIsPosted() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");
        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        Account frozen = savedPayoffAccount("1000.00");
        freezeAndSave(frozen.getLedgerAccount());
        Account closed = accountRepository.save(
                Account.createNew("55".repeat(7), "5".repeat(32), "closed", AccountType.CURRENT, customer, CurrencyCode.TRY));
        closeAndSave(closed, account);

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), frozen, "3".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), closed, "4".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));

        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(cardLedger(issued.cardReference()).getBalance()).isEqualByComparingTo("600.00");
        assertThat(balanceOf(frozen.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(statements()).isEmpty();
    }

    @Test
    void quoteExpiresAtMidnight() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T23:59:00Z");

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-26T00:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Payoff quote expired"))
                .andExpect(jsonPath("$.detail").value("Payoff quote not found or expired"));

        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void purchaseAfterTheQuoteInvalidatesIt() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        purchase(issued.cardReference(), "10.00", "3".repeat(32), "2026-01-25T10:30:00Z");

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "4".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("The payoff amount changed after the quote was made"));

        assertThat(cardLedger(issued.cardReference()).getBalance()).isEqualByComparingTo("610.00");
    }

    @Test
    void aPurchaseRefundedInFullAfterTheQuoteKeepsItGood() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        String purchaseReference = purchase(issued.cardReference(), "10.00", "3".repeat(32), "2026-01-25T10:30:00Z");
        refund(account.getAccountNumber(), purchaseReference, "5".repeat(32), customer.getEmail()).andExpect(status().isCreated());

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "4".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isOk());

        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void quoteOfAnotherCreditAccountIsRejected() throws Exception {
        CreditCardRetrieveResponse quotedCard = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        CreditCardRetrieveResponse otherCard = issueAndActivateCreditCard("2026-01-15T10:00:00Z", "9".repeat(32));

        PayoffQuoteResponse quote = quotePayoff(quotedCard.creditAccountNumber(), "2026-01-25T10:00:00Z");

        closeAccount(otherCard.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Payoff quote not found or expired"));

        assertThat(cardLedger(otherCard.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(cardLedger(quotedCard.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void refundAfterClosingGoesToThePayoffAccount() throws Exception {
        Account payoffAccount = savedPayoffAccount("1000.00");

        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        String purchaseReference = purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        closed(closeAccount(issued.creditAccountNumber(), quote.quoteId(), payoffAccount, "3".repeat(32), "2026-01-25T11:00:00Z"));

        assertThat(balanceOf(payoffAccount.getAccountNumber())).isEqualByComparingTo("400.00");

        mutableClock.setInstant(Instant.parse("2026-01-28T10:00:00Z"));

        refund(account.getAccountNumber(), purchaseReference, "4".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());

        assertThat(balanceOf(payoffAccount.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("0.00");
        assertThat(cardLedger(issued.cardReference()).getBalance()).isEqualByComparingTo("0.00");
        assertThat(cardLedger(issued.cardReference()).getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void refundAfterClosingFollowsAPayoffAccountThatClosedSinceToItsPayoutAccount() throws Exception {
        Account payoffAccount = savedPayoffAccount("600.00");
        Account payoutAccount = accountRepository.save(
                Account.createNew("98765432100124", "3".repeat(32), "payout", AccountType.CURRENT, customer, CurrencyCode.TRY));

        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        String purchaseReference = purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");
        closed(closeAccount(issued.creditAccountNumber(), quote.quoteId(), payoffAccount, "3".repeat(32), "2026-01-25T11:00:00Z"));
        closeAndSave(payoffAccount, payoutAccount);

        mutableClock.setInstant(Instant.parse("2026-01-28T10:00:00Z"));

        refund(account.getAccountNumber(), purchaseReference, "4".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());

        assertThat(balanceOf(payoutAccount.getAccountNumber())).isEqualByComparingTo("600.00");
        assertThat(balanceOf(payoffAccount.getAccountNumber())).isEqualByComparingTo("0.00");
    }

    @Test
    void closingTwiceWithSameIdempotencyKeyClosesOnce() throws Exception {
        CreditCardRetrieveResponse issued = issueAndActivateCreditCard("2026-01-15T10:00:00Z");
        purchase(issued.cardReference(), "600.00", "2".repeat(32), "2026-01-20T10:00:00Z");

        PayoffQuoteResponse quote = quotePayoff(issued.creditAccountNumber(), "2026-01-25T10:00:00Z");

        CreditAccountClosingResponse first = closed(closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:00:00Z"));
        CreditAccountClosingResponse replay = closed(closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "3".repeat(32), "2026-01-25T11:05:00Z"));

        assertThat(replay).isEqualTo(first);
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("0.00");

        closeAccount(issued.creditAccountNumber(), quote.quoteId(), account, "4".repeat(32), "2026-01-25T11:10:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit account closed"));

        mockMvc.perform(post("/api/credit-accounts/{accountNumber}/payoff-quotes", issued.creditAccountNumber())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Credit account closed"));
    }

    private PayoffQuoteResponse quotePayoff(String accountNumber, String at) throws Exception {
        mutableClock.setInstant(Instant.parse(at));

        String body = mockMvc.perform(post("/api/credit-accounts/{accountNumber}/payoff-quotes", accountNumber)
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readValue(body, PayoffQuoteResponse.class);
    }

    private ResultActions closeAccount(String accountNumber, String quoteId, Account payoffAccount, String idempotencyKey, String at) throws Exception {
        return close(accountNumber, new CreditAccountClosingRequest(quoteId, payoffAccount.getAccountNumber(), null), idempotencyKey, at);
    }

    private ResultActions close(String accountNumber, CreditAccountClosingRequest request, String idempotencyKey, String at) throws Exception {
        mutableClock.setInstant(Instant.parse(at));

        return mockMvc.perform(post("/api/credit-accounts/{accountNumber}/close", accountNumber)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private CreditAccountClosingResponse closed(ResultActions closing) throws Exception {
        String body = closing.andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readValue(body, CreditAccountClosingResponse.class);
    }

    private void assertLinesAddUpToClosingBalance(CreditStatement statement) throws Exception {
        String body = mockMvc.perform(get("/api/credit-statements/{statementReference}/lines",
                        statement.getStatementReference())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        BigDecimal balance = statement.getOpeningBalance();

        for(JsonNode line : objectMapper.readTree(body).get("content")) {
            BigDecimal amount = line.get("appliedAmount").decimalValue();
            balance = "DEBIT".equals(line.get("direction").asString()) ? balance.add(amount) : balance.subtract(amount);
        }

        assertThat(balance).isEqualByComparingTo(statement.getClosingBalance());
    }

    private LedgerAccount cardLedger(String cardReference) {
        return transactionTemplate.execute(status -> {
            LedgerAccount ledgerAccount = creditCardRepository.findByCardReference(cardReference).orElseThrow()
                    .getCreditAccount().getLedgerAccount();
            ledgerAccount.getBalance();
            return ledgerAccount;
        });
    }

    private Account savedPayoffAccount(String balance) {
        Account payoffAccount = Account.createNew("98765432100123", "2".repeat(32), "payoff", AccountType.CURRENT, customer, CurrencyCode.TRY);
        payoffAccount.getLedgerAccount().credit(new BigDecimal(balance));
        return accountRepository.save(payoffAccount);
    }

    private Account savedUsdAccount(String balance) {
        Account usdAccount = Account.createNew("76".repeat(7), "7".repeat(32), "usd", AccountType.CURRENT, customer, CurrencyCode.USD);
        usdAccount.getLedgerAccount().credit(new BigDecimal(balance));
        return accountRepository.save(usdAccount);
    }

    private List<CreditStatement> statements() {
        return creditStatementRepository.findAll(Sort.by("statementDate"));
    }

    private CreditCardRetrieveResponse issueAndActivateCreditCard(String at) throws Exception {
        return issueAndActivateCreditCard(at, "1".repeat(32));
    }

    private CreditCardRetrieveResponse issueAndActivateCreditCard(String at, String idempotencyKey) throws Exception {
        mutableClock.setInstant(Instant.parse(at));

        return issueAndActivateCreditCard(CurrencyCode.TRY, idempotencyKey);
    }

    private String purchase(String cardReference, String amount, String idempotencyKey, String at) throws Exception {
        mutableClock.setInstant(Instant.parse(at));

        return transactionReferenceOf(purchase(cardReference, account.getAccountNumber(), amount, CurrencyCode.TRY, idempotencyKey));
    }
}
