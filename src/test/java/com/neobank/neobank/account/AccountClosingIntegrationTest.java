package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountClosingRequest;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.fx.ProviderRateCache;
import com.neobank.neobank.internalaccount.InternalAccountFixtures;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionType;
import com.jayway.jsonpath.JsonPath;
import com.neobank.neobank.application.LoanApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class AccountClosingIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);

    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);

    private static final String MERCHANT_EMAIL = "merchant@example.com";

    @MockitoBean
    private ProviderRateCache providerRateCache;

    @Autowired
    private FxRateService fxRateService;

    @Autowired
    private MutableClock mutableClock;

    private Account payoutAccount;

    @BeforeEach
    void openPayoutAccount() {
        payoutAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void closingPaysTheBalanceOutAndClosesTheAccount() throws Exception {
        credit(account, "1000.00");

        String body = close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.closedAt").exists())
                .andExpect(jsonPath("$.payoutAccountNumber").value(payoutAccount.getAccountNumber()))
                .andExpect(jsonPath("$.payout.debitedAmount").value(1000.00))
                .andExpect(jsonPath("$.payout.debitedCurrency").value("TRY"))
                .andExpect(jsonPath("$.payout.creditedAmount").value(1000.00))
                .andExpect(jsonPath("$.payout.creditedCurrency").value("TRY"))
                .andExpect(content().string(not(containsString("fxRate"))))
                .andReturn().getResponse().getContentAsString();

        String payoutReference = JsonPath.read(body, "$.payout.transactionReference");

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.CLOSED);
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("0.00");
        assertThat(balanceOf(payoutAccount.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.ACCOUNT_CLOSED);
            assertThat(event.getTargetReference()).isEqualTo(account.getAccountNumber());
        });
        assertThat(bankTransactionRepository.findByReference(payoutReference).orElseThrow().getTransactionType())
                .isEqualTo(TransactionType.ACCOUNT_CLOSING_PAYOUT);

        mockMvc.perform(get("/api/transactions/{transactionReference}", payoutReference)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("ACCOUNT_CLOSING_PAYOUT"))
                .andExpect(jsonPath("$.counterparty.accountNumber").value(payoutAccount.getAccountNumber()));

        mockMvc.perform(get("/api/transactions")
                        .param("type", "ACCOUNT_CLOSING_PAYOUT")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].counterpartyName").value("Ada Lovelace"));
    }

    @Test
    void openAccountHasNoClosedAtAndClosingStoresTheClockTime() throws Exception {
        Instant closingTime = Instant.parse("2026-06-15T14:30:00Z");

        mockMvc.perform(get("/api/accounts/{accountNumber}", account.getAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedAt").doesNotExist());

        mutableClock.setInstant(closingTime);

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedAt").value(closingTime.toString()));

        assertThat(ledgerAccountRepository.findById(account.getLedgerAccount().getId()).orElseThrow().getClosedAt())
                .isEqualTo(closingTime);

        mockMvc.perform(get("/api/accounts/{accountNumber}", account.getAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedAt").value(closingTime.toString()));
    }

    @Test
    void payoutInAnotherCurrencyIsConvertedWithTheLockedRate() throws Exception {
        Account usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.USD));
        credit(account, "4000.00");
        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        close(account, usdAccount.getAccountNumber(), lockId, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payout.debitedAmount").value(4000.00))
                .andExpect(jsonPath("$.payout.creditedAmount").value(100.00))
                .andExpect(jsonPath("$.payout.creditedCurrency").value("USD"))
                .andExpect(jsonPath("$.payout.fxRate").exists());

        assertThat(balanceOf(usdAccount.getAccountNumber())).isEqualByComparingTo("100.00");
        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.TRY).orElseThrow().getLedgerAccount())).isEqualByComparingTo("4000.00");
        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.USD).orElseThrow().getLedgerAccount())).isEqualByComparingTo("-100.00");
    }

    @Test
    void payoutInAnotherCurrencyNeedsALock() throws Exception {
        Account usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.USD));
        credit(account, "4000.00");

        close(account, usdAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Fx rate lock unavailable"));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("4000.00");
    }

    @Test
    void balanceThatConvertsToNothingIsRejected() throws Exception {
        Account usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.USD));
        credit(account, "0.01");
        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        close(account, usdAccount.getAccountNumber(), lockId, "1".repeat(32), customer.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid account closing"));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("0.01");
    }

    @Test
    void emptyAccountClosesWithoutAPayoutOrALockEvenInAnotherCurrency() throws Exception {
        Account usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.USD));

        close(account, usdAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedAt").exists())
                .andExpect(jsonPath("$.payoutAccountNumber").value(usdAccount.getAccountNumber()))
                .andExpect(content().string(not(containsString("payout\""))));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.CLOSED);
        assertThat(bankTransactionRepository.count()).isZero();
        assertThat(idempotencyRecordRepository.findAll()).singleElement()
                .satisfies(record -> assertThat(record.getResultReference()).isEqualTo(account.getLedgerAccount().getLedgerReference()));
    }

    @Test
    void lockIdIsRejectedWhenNothingIsConverted() throws Exception {
        credit(account, "1000.00");

        close(account, payoutAccount.getAccountNumber(), "123e4567-e89b-42d3-a456-426614174000", "1".repeat(32), customer.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid account closing"));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void replayReturnsTheSameClosingWithoutPayingTwice() throws Exception {
        credit(account, "1000.00");

        String first = close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String replay = close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(replay).isEqualTo(first);
        assertThat(bankTransactionRepository.count()).isOne();
        assertThat(auditEventRepository.count()).isOne();
        assertThat(balanceOf(payoutAccount.getAccountNumber())).isEqualByComparingTo("1000.00");
    }

    @Test
    void replayOfAPayoutInAnotherCurrencyReturnsTheCustomerLegsNotTheClearingLegs() throws Exception {
        Account usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.USD));
        credit(account, "4000.00");
        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        String first = close(account, usdAccount.getAccountNumber(), lockId, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        close(account, usdAccount.getAccountNumber(), lockId, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(content().json(first))
                .andExpect(jsonPath("$.payout.debitedCurrency").value("TRY"))
                .andExpect(jsonPath("$.payout.creditedCurrency").value("USD"));

        assertThat(balanceOf(usdAccount.getAccountNumber())).isEqualByComparingTo("100.00");
        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.TRY).orElseThrow().getLedgerAccount())).isEqualByComparingTo("4000.00");
    }

    @Test
    void replayOfAnEmptyClosingReturnsTheSameResponse() throws Exception {
        String first = close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(first));
    }

    @Test
    void closedAccountCannotCloseAgainWithANewKey() throws Exception {
        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk());

        close(account, payoutAccount.getAccountNumber(), null, "2".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));
    }

    @Test
    void frozenAccountCannotClose() throws Exception {
        freezeAndSave(account.getLedgerAccount());

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));
    }

    @Test
    void accountCannotBePaidOutToItself() throws Exception {
        close(account, account.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid account closing"));
    }

    @Test
    void closedPayoutAccountIsRejected() throws Exception {
        Account other = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.TRY));
        closeAndSave(payoutAccount, other);

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Payout account is closed"));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void anotherCustomersAccountsAreNotFound() throws Exception {
        Customer stranger = customerRepository.save(Customer.createNew("stranger@example.com", "{bcrypt}password-hash", "Grace Hopper"));
        Account strangersAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), stranger, CurrencyCode.TRY));

        close(account, strangersAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Payout account not found"));

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), stranger.getEmail())
                .andExpect(status().isNotFound());

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void accountWithHoldsCannotClose() throws Exception {
        credit(account, "1000.00");
        holdAndSave(account.getLedgerAccount(), new BigDecimal("100.00"));

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account cannot be closed"))
                .andExpect(jsonPath("$.detail").value("Account has card payments on hold"));
    }

    @Test
    void accountRepayingAnActiveLoanCannotClose() throws Exception {
        loanRepository.save(Loan.createNew(
                "a".repeat(32),
                "b".repeat(32),
                customer,
                payoutAccount,
                account,
                new BigDecimal("20000.00"),
                new BigDecimal("0.4499"),
                12,
                LocalDate.of(2026, 1, 15)
        ));

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account cannot be closed"));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void accountUsedByAPendingLoanApplicationCannotCloseUntilItIsCancelled() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-04-15T10:00:00Z"));
        LoanApplication application = applicationRepository.save(loanApplicationRepaidFrom(account));

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account cannot be closed"))
                .andExpect(jsonPath("$.detail").value(containsString(application.getApplicationReference())));

        mockMvc.perform(post("/api/applications/{reference}/cancel", application.getApplicationReference())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk());

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk());
    }

    @Test
    void anExpiredLoanApplicationDoesNotStopTheClosing() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-04-15T10:00:00Z"));
        applicationRepository.save(loanApplicationRepaidFrom(account));
        mutableClock.setInstant(Instant.parse("2026-05-15T10:00:00Z"));

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk());
    }

    @Test
    void accountThatOnlyPaidOutALoanOrRepaidOneThatIsPaidOffCanClose() throws Exception {
        loanRepository.save(Loan.createNew(
                "a".repeat(32),
                "b".repeat(32),
                customer,
                account,
                payoutAccount,
                new BigDecimal("20000.00"),
                new BigDecimal("0.4499"),
                12,
                LocalDate.of(2026, 1, 15)
        ));

        Loan paidOff = Loan.createNew(
                "c".repeat(32),
                "d".repeat(32),
                customer,
                payoutAccount,
                account,
                new BigDecimal("20000.00"),
                new BigDecimal("0.4499"),
                12,
                LocalDate.of(2026, 1, 15)
        );
        // a loan is paid off once its ledger is closed
        paidOff.getLedgerAccount().close(clock.instant());
        loanRepository.save(paidOff);

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk());

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void merchantCannotCloseWhileACardPaymentWaitsForCaptureButCanAfterCapturingIt() throws Exception {
        Account merchantAccount = merchantWithAPendingAuthorization();
        Account merchantPayout = merchantPayoutAccount(merchantAccount);
        String authorizationReference = cardAuthorizationRepository.findAll().getFirst().getReference();

        close(merchantAccount, merchantPayout.getAccountNumber(), null, "5".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Account has card payments waiting for capture"));

        capture(MERCHANT_ACCOUNT_NUMBER, authorizationReference, "100.00", "6".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        close(merchantAccount, merchantPayout.getAccountNumber(), null, "7".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payout.debitedAmount").value(100.00));
    }

    @Test
    void anExpiredAuthorizationDoesNotStopTheMerchantClosing() throws Exception {
        Account merchantAccount = merchantWithAPendingAuthorization();
        Account merchantPayout = merchantPayoutAccount(merchantAccount);

        mutableClock.setInstant(Instant.now().plus(Duration.ofDays(8)));

        close(merchantAccount, merchantPayout.getAccountNumber(), null, "5".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isOk());
    }

    @Test
    void aPaymentToAMerchantWhoseAccountIsClosingWaitsForTheClosingAndIsRejected() throws Exception {
        credit(account, "1000.00");
        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());
        Account merchantAccount = savedMerchantAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER, "3".repeat(32), CurrencyCode.TRY);
        Account merchantPayout = merchantPayoutAccount(merchantAccount);

        CountDownLatch merchantLocked = new CountDownLatch(1);
        CountDownLatch paymentSent = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            // closes the merchant the way the closing service does, and holds its lock while the payment arrives
            Future<?> closing = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                Account locked = accountRepository.findAndLockById(merchantAccount.getId()).orElseThrow();
                locked.close(accountRepository.findById(merchantPayout.getId()).orElseThrow(), clock.instant());
                accountRepository.flush();
                merchantLocked.countDown();

                try {
                    assertThat(paymentSent.await(20, TimeUnit.SECONDS)).isTrue();
                    Thread.sleep(1000);
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertThat(merchantLocked.await(20, TimeUnit.SECONDS)).isTrue();
            paymentSent.countDown();

            purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, "100.00", CurrencyCode.TRY, "4".repeat(32))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value("Merchant's account is closed"));

            closing.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(cardAuthorizationRepository.count()).isZero();
        assertThat(ledgerAccountRepository.findById(account.getLedgerAccount().getId()).orElseThrow().getHeldAmount())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void twoAccountsClosingIntoEachOtherAtOnceCloseOnlyOne() throws Exception {
        credit(account, "1000.00");
        credit(payoutAccount, "500.00");

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Integer> first = executor.submit(() -> {
                start.await();
                return close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> second = executor.submit(() -> {
                start.await();
                return close(payoutAccount, account.getAccountNumber(), null, "2".repeat(32), customer.getEmail())
                        .andReturn().getResponse().getStatus();
            });

            start.countDown();

            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        } finally {
            executor.shutdownNow();
        }

        // whichever closed paid everything into the other, so no money was lost
        assertThat(balanceOf(account.getAccountNumber()).add(balanceOf(payoutAccount.getAccountNumber())))
                .isEqualByComparingTo("1500.00");
        assertThat(List.of(statusOf(account), statusOf(payoutAccount)))
                .containsExactlyInAnyOrder(LedgerAccountStatus.ACTIVE, LedgerAccountStatus.CLOSED);
    }

    @Test
    void movingALoanToAnAccountThatIsClosingWaitsForTheClosingAndIsRejected() throws Exception {
        Loan loan = savedLoanRepaidFrom(payoutAccount);

        CountDownLatch accountLocked = new CountDownLatch(1);
        CountDownLatch changeSent = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            // closes the account the way the closing service does, and holds its lock while the change arrives
            Future<?> closing = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                Account locked = accountRepository.findAndLockById(account.getId()).orElseThrow();
                locked.close(accountRepository.findById(payoutAccount.getId()).orElseThrow(), clock.instant());
                accountRepository.flush();
                accountLocked.countDown();

                try {
                    assertThat(changeSent.await(20, TimeUnit.SECONDS)).isTrue();
                    Thread.sleep(1000);
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertThat(accountLocked.await(20, TimeUnit.SECONDS)).isTrue();
            changeSent.countDown();

            changeRepaymentAccount(loan, account)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value("Account is closed"));

            closing.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(repaymentAccountNumberOf(loan)).isEqualTo(payoutAccount.getAccountNumber());
    }

    @Test
    void closingWaitsForALoanMovingToTheAccountAndThenRefuses() throws Exception {
        Loan loan = savedLoanRepaidFrom(payoutAccount);

        CountDownLatch accountLocked = new CountDownLatch(1);
        CountDownLatch closingSent = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            // moves the loan the way the loan service does, and holds the account's share lock while the closing arrives
            Future<?> change = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                Account locked = accountRepository
                        .findForShareByAccountNumberAndCustomer_Email(account.getAccountNumber(), customer.getEmail())
                        .orElseThrow();
                loanRepository.findById(loan.getId()).orElseThrow().changeRepaymentAccount(locked);
                loanRepository.flush();
                accountLocked.countDown();

                try {
                    assertThat(closingSent.await(20, TimeUnit.SECONDS)).isTrue();
                    Thread.sleep(1000);
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertThat(accountLocked.await(20, TimeUnit.SECONDS)).isTrue();
            closingSent.countDown();

            close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value("Account repays an active loan; change the loan's repayment account first"));

            change.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(repaymentAccountNumberOf(loan)).isEqualTo(account.getAccountNumber());
    }

    @Test
    void closingClosesTheDebitCardsOfTheAccount() throws Exception {
        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());

        close(account, payoutAccount.getAccountNumber(), null, "1".repeat(32), customer.getEmail())
                .andExpect(status().isOk());

        assertThat(debitCardRepository.findByCardReference(CARD_REFERENCE).orElseThrow().getStatus())
                .isEqualTo(CardStatus.CLOSED);
    }

    private Account merchantWithAPendingAuthorization() throws Exception {
        credit(account, "1000.00");
        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());
        Account merchantAccount = savedMerchantAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER, "3".repeat(32), CurrencyCode.TRY);

        purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, "100.00", CurrencyCode.TRY, "4".repeat(32))
                .andExpect(status().isCreated());

        return merchantAccount;
    }

    private Account merchantPayoutAccount(Account merchantAccount) {
        return accountRepository.save(
                TestFixtures.currentAccount("98765432100001", "e".repeat(32), merchantAccount.getCustomer(), CurrencyCode.TRY));
    }

    private Loan savedLoanRepaidFrom(Account repaymentAccount) {
        return loanRepository.save(Loan.createNew(
                "a".repeat(32),
                "b".repeat(32),
                customer,
                repaymentAccount,
                repaymentAccount,
                new BigDecimal("20000.00"),
                new BigDecimal("0.4499"),
                12,
                LocalDate.of(2026, 1, 15)
        ));
    }

    private String repaymentAccountNumberOf(Loan loan) {
        return transactionTemplate.execute(status ->
                loanRepository.findById(loan.getId()).orElseThrow().getRepaymentAccount().getAccountNumber());
    }

    private ResultActions changeRepaymentAccount(Loan loan, Account newRepaymentAccount) throws Exception {
        return mockMvc.perform(put("/api/loans/{loanReference}/repayment-account", loan.getLoanReference())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoanRepaymentAccountChangeRequest(newRepaymentAccount.getAccountNumber())))
                .with(user(customer.getEmail())).with(csrf()));
    }

    private void credit(Account target, String amount) {
        target.getLedgerAccount().credit(new BigDecimal(amount));
        ledgerAccountRepository.save(target.getLedgerAccount());
    }

    private LoanApplication loanApplicationRepaidFrom(Account repaymentAccount) {
        return LoanApplication.createNew(
                "e".repeat(32),
                customer,
                payoutAccount,
                repaymentAccount,
                new BigDecimal("20000.00"),
                12,
                new BigDecimal("0.4499"),
                mutableClock.instant(),
                Duration.ofDays(30)
        );
    }

    private LedgerAccountStatus statusOf(Account target) {
        return ledgerAccountRepository.findById(target.getLedgerAccount().getId()).orElseThrow().getStatus();
    }

    private ResultActions close(Account target, String payoutAccountNumber, String lockId, String idempotencyKey, String email) throws Exception {
        return mockMvc.perform(post("/api/accounts/{accountNumber}/close", target.getAccountNumber())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AccountClosingRequest(payoutAccountNumber, lockId)))
                .header("Idempotency-Key", idempotencyKey)
                .with(user(email)).with(csrf()));
    }
}
