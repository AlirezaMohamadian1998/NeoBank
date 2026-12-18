package com.neobank.neobank.savings;

import com.jayway.jsonpath.JsonPath;
import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountClosingService;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.account.dto.AccountClosingRequest;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountFixtures;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.TestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.*;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// the seeded TRY schedule (from 2026-12-04, minimum 2,500, 35% up to 50,000) makes 36,500 earn exactly 35.00 a day
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import({TestContainerConfiguration.class, MutableClockConfiguration.class})
class SavingsInterestIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private SavingsInterestService savingsInterestService;

    @Autowired
    private SavingsInterestJob savingsInterestJob;

    @Autowired
    private AccountClosingService accountClosingService;

    @Autowired
    private LedgerPostingService ledgerPostingService;

    @Autowired
    private ReferenceGenerator referenceGenerator;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InterestRateScheduleRepository interestRateScheduleRepository;

    private InternalAccount interestExpenseAccount;

    @BeforeEach
    void setUpInterestExpenseAccount() {
        interestExpenseAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_EXPENSE,
                LedgerAccount.createNew("6e2d9b31c8f54a07b1d3e5f7a9c0b2d4", LedgerAccountType.EXPENSE, CurrencyCode.TRY, null, null)
        ));
    }

    private final List<InterestRateSchedule> addedSchedules = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        // periods point at the schedules their lines used, so they go first
        if(!addedSchedules.isEmpty()) {
            interestPeriodRepository.deleteAll();
            interestRateScheduleRepository.deleteAll(addedSchedules);
        }

        mutableClock.reset();
    }

    @Test
    void interestIsPaidOnThePaymentDayAndNotBefore() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        payDueInterest(savings, "2027-02-14T01:00:00Z");
        assertThat(interestPeriodRepository.count()).isZero();

        payDueInterest(savings, "2027-02-15T01:00:00Z");

        InterestPeriod period = onlyPeriod();
        assertThat(period.getPeriodStart()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(period.getPeriodEnd()).isEqualTo(LocalDate.of(2027, 2, 15));
        assertThat(period.getAmount()).isEqualByComparingTo("1085.00");

        BankTransaction transaction = bankTransactionRepository.findById(period.getTransaction().getId()).orElseThrow();
        assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.SAVINGS_INTEREST);
        assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(transaction.getRequestedAmount()).isEqualByComparingTo("1085.00");

        assertThat(ledgerBalance(savings.getLedgerAccount())).isEqualByComparingTo("37585.00");
        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, interestExpenseAccount.getLedgerAccount())).isEqualByComparingTo("1085.00");
    }

    @Test
    void aFrozenSavingsAccountIsStillPaidItsInterest() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        freezeAndSave(savings.getLedgerAccount());

        payDueInterest(savings, "2027-02-15T01:00:00Z");

        assertThat(onlyPeriod().getAmount()).isEqualByComparingTo("1085.00");
        assertThat(ledgerBalance(savings.getLedgerAccount())).isEqualByComparingTo("37585.00");
    }

    @Test
    void anAccountOpenedOnThe30thIsFirstPaidOnThe28thOfFebruary() {
        Account savings = openSavingsAccount("2027-01-30T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-30T12:00:00Z");

        payDueInterest(savings, "2027-02-28T01:00:00Z");

        InterestPeriod period = onlyPeriod();
        assertThat(period.getPeriodStart()).isEqualTo(LocalDate.of(2027, 1, 30));
        assertThat(period.getPeriodEnd()).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(period.getAmount()).isEqualByComparingTo("1015.00");
    }

    @Test
    void anAccountOpenedBeforeTheFirstScheduleGetsNoRecordsBeforeItAndEarnsFromItsEffectiveDate() {
        Account savings = openSavingsAccount("2026-09-20T10:00:00Z");
        deposit(savings, "36500.00", "2026-09-20T12:00:00Z");

        payDueInterest(savings, "2026-12-20T01:00:00Z");

        InterestPeriod period = onlyPeriod();
        assertThat(period.getPeriodStart()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(period.getPeriodEnd()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(period.getLines()).extracting(InterestBreakdownLine::getStartDate).containsExactly(LocalDate.of(2026, 12, 4));
        assertThat(period.getAmount()).isEqualByComparingTo("560.00");
    }

    @Test
    void aPeriodBelowTheMinimumIsRecordedWithoutATransaction() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "2000.00", "2027-01-15T12:00:00Z");

        payDueInterest(savings, "2027-02-15T01:00:00Z");

        InterestPeriod period = onlyPeriod();
        assertThat(period.getAmount()).isEqualByComparingTo("0.00");
        assertThat(period.getTransaction()).isNull();
        assertThat(ledgerBalance(savings.getLedgerAccount())).isEqualByComparingTo("2000.00");
    }

    @Test
    void missedPeriodsAreEachPaidSeparately() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        payDueInterest(savings, "2027-03-15T01:00:00Z");

        // the first payment is posted on the day of the catch-up, so the second period does not earn on it
        assertThat(periodsOldestFirst())
                .extracting(InterestPeriod::getPeriodStart, InterestPeriod::getPeriodEnd, InterestPeriod::getAmount)
                .containsExactly(
                        tuple(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 2, 15), new BigDecimal("1085.00")),
                        tuple(LocalDate.of(2027, 2, 15), LocalDate.of(2027, 3, 15), new BigDecimal("980.00"))
                );
        assertThat(ledgerBalance(savings.getLedgerAccount())).isEqualByComparingTo("38565.00");
    }

    @Test
    void paidInterestEarnsInterestInTheNextPeriod() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        payDueInterest(savings, "2027-02-15T01:00:00Z");
        payDueInterest(savings, "2027-03-15T01:00:00Z");

        // 37,585 x 35% / 365 x 28 days = 1009.13..., against 980.00 without the first payment
        assertThat(periodsOldestFirst())
                .extracting(InterestPeriod::getAmount)
                .containsExactly(new BigDecimal("1085.00"), new BigDecimal("1009.13"));
    }

    @Test
    void runningTwiceOnTheSameDayPaysOnce() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        payDueInterest(savings, "2027-02-15T01:00:00Z");
        payDueInterest(savings, "2027-02-15T01:00:00Z");

        assertThat(interestPeriodRepository.count()).isEqualTo(1);
        assertThat(ledgerBalance(savings.getLedgerAccount())).isEqualByComparingTo("37585.00");
    }

    @Test
    void theJobPaysSavingsAccountsOnly() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        deposit(account, "36500.00", "2027-01-15T12:00:00Z");

        mutableClock.setInstant(Instant.parse("2027-02-15T01:00:00Z"));
        savingsInterestJob.payDueInterest();

        assertThat(onlyPeriod().getAccount().getId()).isEqualTo(savings.getId());
        assertThat(ledgerBalance(account.getLedgerAccount())).isEqualByComparingTo("36500.00");
    }

    @Test
    void aPaidAccountIsDueAgainAMonthAfterItsLastPeriodEnded() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        payDueInterest(savings, "2027-02-15T01:00:00Z");

        assertThat(interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(LocalDate.of(2027, 2, 14))).isEmpty();
        assertThat(interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(LocalDate.of(2027, 2, 15))).containsExactly(savings.getId());
    }

    @Test
    void closingPaysTheInterestEarnedSoFarBeforeThePayout() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        closeAccount(savings, "2027-01-25T10:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payout.debitedAmount").value(36850.00));

        InterestPeriod period = onlyPeriod();
        assertThat(period.getPeriodEnd()).isEqualTo(LocalDate.of(2027, 1, 25));
        assertThat(period.getAmount()).isEqualByComparingTo("350.00");
        assertThat(ledgerBalance(account.getLedgerAccount())).isEqualByComparingTo("36850.00");
    }

    @Test
    void closingAfterAMissedPaymentDayPaysTheFinishedPeriodOnceAndThenTheDaysSince() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        String body = closeAccount(savings, "2027-02-20T10:00:00Z")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<InterestPeriod> periods = periodsOldestFirst();

        assertThat(periods).extracting(InterestPeriod::getPeriodStart, InterestPeriod::getPeriodEnd).containsExactly(
                tuple(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 2, 15)),
                tuple(LocalDate.of(2027, 2, 15), LocalDate.of(2027, 2, 20))
        );
        assertThat(periods.getFirst().getAmount()).isEqualByComparingTo("1085.00");
        assertThat(periods.getLast().getAmount()).isPositive();

        BigDecimal paidOut = new BigDecimal("36500.00").add(periods.getFirst().getAmount()).add(periods.getLast().getAmount());
        assertThat(new BigDecimal(JsonPath.read(body, "$.payout.debitedAmount").toString())).isEqualByComparingTo(paidOut);
        assertThat(ledgerBalance(account.getLedgerAccount())).isEqualByComparingTo(paidOut);
    }

    @Test
    void theJobRunningDuringAClosingWaitsAndPaysNothingTwice() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        mutableClock.setInstant(Instant.parse("2027-02-15T10:00:00Z"));

        CountDownLatch closingDone = new CountDownLatch(1);
        CountDownLatch jobStarted = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            // the closing pays the due period and keeps the account locked while the job runs
            Future<?> closing = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                accountClosingService.close(
                        savings.getAccountNumber(),
                        new AccountClosingRequest(account.getAccountNumber(), null),
                        IDEMPOTENCY_KEY,
                        customer.getEmail()
                );
                closingDone.countDown();

                try {
                    assertThat(jobStarted.await(20, TimeUnit.SECONDS)).isTrue();
                    Thread.sleep(1000);
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertThat(closingDone.await(20, TimeUnit.SECONDS)).isTrue();
            jobStarted.countDown();
            savingsInterestJob.payDueInterest();

            closing.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(onlyPeriod().getAmount()).isEqualByComparingTo("1085.00");
        assertThat(ledgerBalance(savings.getLedgerAccount())).isEqualByComparingTo("0.00");
        assertThat(ledgerBalance(account.getLedgerAccount())).isEqualByComparingTo("37585.00");
        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, interestExpenseAccount.getLedgerAccount())).isEqualByComparingTo("1085.00");
    }

    @Test
    void closingOnTheOpeningDayPaysNoInterest() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        closeAccount(savings, "2027-01-15T14:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payout.debitedAmount").value(36500.00));

        assertThat(interestPeriodRepository.count()).isZero();
    }

    @Test
    void closingOnAPaymentDayPaysOnlyTheFinishedPeriod() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        closeAccount(savings, "2027-02-15T10:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payout.debitedAmount").value(37585.00));

        assertThat(onlyPeriod().getPeriodEnd()).isEqualTo(LocalDate.of(2027, 2, 15));
    }

    @Test
    void aClosedSavingsAccountIsNotPickedByTheJob() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        close(savings);

        assertThat(interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(LocalDate.of(2027, 1, 1))).isEmpty();
    }

    @Test
    void aClosedSavingsAccountShowsItsPayoutAccountAndNoInterest() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        close(savings);

        getAccount(savings, "2027-01-25T10:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.payoutAccountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.savingsInterest").doesNotExist());
    }

    @Test
    void aSavingsAccountNotPaidYetIsAlwaysCheckedAndACurrentAccountNever() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");

        assertThat(interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(LocalDate.of(2027, 1, 1))).containsExactly(savings.getId());
    }

    @Test
    void aSavingsAccountShowsTheInterestAccruedThroughYesterday() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        getAccount(savings, "2027-01-25T10:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.savingsInterest.accruedInterest").value(350.00))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown.length()").value(1))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown[0].lowerLimit").value(0.00))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown[0].annualRate").value(0.35))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown[0].startDate").value("2027-01-15"))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown[0].endDate").value("2027-01-25"))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown[0].amount").value(350.00))
                .andExpect(jsonPath("$.savingsInterest.nextPaymentDate").value("2027-02-15"));
    }

    @Test
    void afterAPaymentTheAccruedInterestStartsAgainFromZero() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        payDueInterest(savings, "2027-02-15T01:00:00Z");

        getAccount(savings, "2027-02-15T10:00:00Z")
                .andExpect(jsonPath("$.balance").value(37585.00))
                .andExpect(jsonPath("$.savingsInterest.accruedInterest").value(0.00))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown", empty()))
                .andExpect(jsonPath("$.savingsInterest.nextPaymentDate").value("2027-03-15"));
    }

    @Test
    void aFinishedPeriodTheJobHasNotPaidYetIsNotShownAsAccrued() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");

        getAccount(savings, "2027-02-16T10:00:00Z")
                .andExpect(jsonPath("$.savingsInterest.accruedInterest").value(35.00))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown[0].startDate").value("2027-02-15"))
                .andExpect(jsonPath("$.savingsInterest.nextPaymentDate").value("2027-03-15"));
    }

    @Test
    void aSavingsAccountBelowTheMinimumShowsNothingAccrued() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "2000.00", "2027-01-15T12:00:00Z");

        getAccount(savings, "2027-01-25T10:00:00Z")
                .andExpect(jsonPath("$.savingsInterest.accruedInterest").value(0.00))
                .andExpect(jsonPath("$.savingsInterest.accruedBreakdown", empty()));
    }

    @Test
    void onlySavingsAccountsShowSavingsInterest() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");

        getAccount(account, "2027-01-25T10:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.savingsInterest").doesNotExist());

        mockMvc.perform(get("/api/accounts").with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.accountNumber == '%s')].savingsInterest".formatted(account.getAccountNumber())).doesNotExist())
                .andExpect(jsonPath("$[?(@.accountNumber == '%s')].savingsInterest.nextPaymentDate".formatted(savings.getAccountNumber()), contains("2027-02-15")));
    }

    @Test
    void anInterestPaymentIsALineInTheAccountHistory() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        payDueInterest(savings, "2027-02-15T01:00:00Z");

        mockMvc.perform(get("/api/transactions")
                        .param("accountNumber", savings.getAccountNumber())
                        .param("type", "SAVINGS_INTEREST")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].transactionType").value("SAVINGS_INTEREST"))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].appliedAmount").value(1085.00))
                .andExpect(jsonPath("$.content[0].balanceAfter").value(37585.00));
    }

    @Test
    void theInterestDetailShowsThePeriodAndItsBreakdown() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        payDueInterest(savings, "2027-02-15T01:00:00Z");

        getTransaction(onlyPeriod(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("SAVINGS_INTEREST"))
                .andExpect(jsonPath("$.requestedAmount").value(1085.00))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(savings.getAccountNumber()))
                .andExpect(jsonPath("$.periodStart").value("2027-01-15"))
                .andExpect(jsonPath("$.periodEnd").value("2027-02-15"))
                .andExpect(jsonPath("$.breakdown.length()").value(1))
                .andExpect(jsonPath("$.breakdown[0].lowerLimit").value(0.00))
                .andExpect(jsonPath("$.breakdown[0].annualRate").value(0.35))
                .andExpect(jsonPath("$.breakdown[0].startDate").value("2027-01-15"))
                .andExpect(jsonPath("$.breakdown[0].endDate").value("2027-02-15"))
                .andExpect(jsonPath("$.breakdown[0].amount").value(1085.00));
    }

    @Test
    void aPeriodSplitByARateChangeShowsEachLineWithItsDates() throws Exception {
        // 73% makes 36,500 earn 73.00 a day: 17 days x 35.00 before the change, 14 days x 73.00 after
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal("0.73"));
        addedSchedules.add(interestRateScheduleRepository.save(
                InterestRateSchedule.createNew(CurrencyCode.TRY, LocalDate.of(2027, 2, 1), new BigDecimal("2500"), rates)
        ));

        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        payDueInterest(savings, "2027-02-15T01:00:00Z");

        getTransaction(onlyPeriod(), customer.getEmail())
                .andExpect(jsonPath("$.requestedAmount").value(1617.00))
                .andExpect(jsonPath("$.breakdown[*].annualRate", contains(0.35, 0.73)))
                .andExpect(jsonPath("$.breakdown[*].startDate", contains("2027-01-15", "2027-02-01")))
                .andExpect(jsonPath("$.breakdown[*].endDate", contains("2027-02-01", "2027-02-15")))
                .andExpect(jsonPath("$.breakdown[*].amount", contains(595.00, 1022.00)));
    }

    @Test
    void anotherCustomerCannotSeeTheInterestDetail() throws Exception {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");
        deposit(savings, "36500.00", "2027-01-15T12:00:00Z");
        payDueInterest(savings, "2027-02-15T01:00:00Z");

        getTransaction(onlyPeriod(), "someone-else@example.com")
                .andExpect(status().isNotFound());
    }

    private Account openSavingsAccount(String at) {
        mutableClock.setInstant(Instant.parse(at));

        return accountRepository.save(Account.createNew(
                "12345678900988", "7f3c8a21d9e64b5fa2c17e9084bd6a32", null, AccountType.SAVINGS, customer, CurrencyCode.TRY
        ));
    }

    private void deposit(Account target, String amount, String at) {
        mutableClock.setInstant(Instant.parse(at));

        transactionTemplate.executeWithoutResult(status -> {
            LedgerAccount accountLedger = ledgerAccountRepository.findById(target.getLedgerAccount().getId()).orElseThrow();
            LedgerAccount settlementLedger = ledgerAccountRepository.findById(internalAccountTRY.getLedgerAccount().getId()).orElseThrow();

            BankTransaction transaction = BankTransaction.createNew(
                    new BigDecimal(amount),
                    CurrencyCode.TRY,
                    TransactionType.DEPOSIT,
                    referenceGenerator.generate(),
                    null
            );

            ledgerPostingService.post(transaction, settlementLedger, EntryDirection.DEBIT, new BigDecimal(amount));
            ledgerPostingService.post(transaction, accountLedger, EntryDirection.CREDIT, new BigDecimal(amount));
            transaction.complete();
            bankTransactionRepository.save(transaction);
        });
    }

    private void close(Account savings) {
        transactionTemplate.executeWithoutResult(status ->
                accountRepository.findById(savings.getId()).orElseThrow()
                        .close(accountRepository.findById(account.getId()).orElseThrow(), mutableClock.instant()));
    }

    private void payDueInterest(Account savings, String at) {
        Instant instant = Instant.parse(at);
        mutableClock.setInstant(instant);
        savingsInterestService.payDueInterest(savings.getId(), LocalDate.ofInstant(instant, ZoneOffset.UTC));
    }

    private ResultActions closeAccount(Account savings, String at) throws Exception {
        mutableClock.setInstant(Instant.parse(at));

        return mockMvc.perform(post("/api/accounts/{accountNumber}/close", savings.getAccountNumber())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"payoutAccountNumber\":\"" + account.getAccountNumber() + "\"}")
                .header("Idempotency-Key", IDEMPOTENCY_KEY)
                .with(user(customer.getEmail())).with(csrf()));
    }

    private ResultActions getAccount(Account target, String at) throws Exception {
        mutableClock.setInstant(Instant.parse(at));

        return mockMvc.perform(get("/api/accounts/{accountNumber}", target.getAccountNumber())
                .with(user(customer.getEmail())));
    }

    private ResultActions getTransaction(InterestPeriod period, String customerEmail) throws Exception {
        String reference = bankTransactionRepository.findById(period.getTransaction().getId()).orElseThrow().getReference();

        return mockMvc.perform(get("/api/transactions/{transactionReference}", reference)
                .with(user(customerEmail)));
    }

    private InterestPeriod onlyPeriod() {
        List<InterestPeriod> periods = periodsOldestFirst();
        assertThat(periods).hasSize(1);
        return periods.getFirst();
    }

    // loads the lines inside a transaction so getAmount works on the detached periods
    private List<InterestPeriod> periodsOldestFirst() {
        return transactionTemplate.execute(status -> interestPeriodRepository.findAll().stream()
                .peek(period -> period.getLines().size())
                .sorted(Comparator.comparing(InterestPeriod::getPeriodStart))
                .toList());
    }

    private BigDecimal ledgerBalance(LedgerAccount ledgerAccount) {
        return ledgerAccountRepository.findById(ledgerAccount.getId()).orElseThrow().getBalance();
    }
}
