package com.neobank.neobank.savings;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.MySqlTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

// the seeded TRY schedule (from 2026-12-04, minimum 2,500, 35% up to 50,000) makes 36,500 earn exactly 35.00 a day
@SpringBootTest
@ActiveProfiles("integration")
@Import({MySqlTestContainerConfiguration.class, MutableClockConfiguration.class})
class SavingsInterestIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private SavingsInterestService savingsInterestService;

    @Autowired
    private SavingsInterestJob savingsInterestJob;

    @Autowired
    private LedgerPostingService ledgerPostingService;

    @Autowired
    private ReferenceGenerator referenceGenerator;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private MutableClock mutableClock;

    private InternalAccount interestExpenseAccount;

    @BeforeEach
    void setUpInterestExpenseAccount() {
        interestExpenseAccount = internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_EXPENSE,
                LedgerAccount.createNew("6e2d9b31c8f54a07b1d3e5f7a9c0b2d4", LedgerAccountType.EXPENSE, CurrencyCode.TRY, BigDecimal.ZERO, null)
        ));
    }

    @AfterEach
    void resetClock() {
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
        assertThat(ledgerBalance(interestExpenseAccount.getLedgerAccount())).isEqualByComparingTo("1085.00");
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
    void anAccountOpenedBeforeTheFirstScheduleEarnsFromItsEffectiveDate() {
        Account savings = openSavingsAccount("2026-11-20T10:00:00Z");
        deposit(savings, "36500.00", "2026-11-20T12:00:00Z");

        payDueInterest(savings, "2026-12-20T01:00:00Z");

        InterestPeriod period = onlyPeriod();
        assertThat(period.getPeriodStart()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(period.getPeriodEnd()).isEqualTo(LocalDate.of(2026, 12, 20));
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
    void aSavingsAccountNotPaidYetIsAlwaysCheckedAndACurrentAccountNever() {
        Account savings = openSavingsAccount("2027-01-15T10:00:00Z");

        assertThat(interestPeriodRepository.findIdsOfSavingsAccountsWithInterestDue(LocalDate.of(2027, 1, 1))).containsExactly(savings.getId());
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

    private void payDueInterest(Account savings, String at) {
        Instant instant = Instant.parse(at);
        mutableClock.setInstant(instant);
        savingsInterestService.payDueInterest(savings.getId(), LocalDate.ofInstant(instant, ZoneOffset.UTC));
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
