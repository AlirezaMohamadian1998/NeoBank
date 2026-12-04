package com.neobank.neobank.savings;

import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class InterestCalculatorTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2027, 1, 5);
    private static final LocalDate PERIOD_END = LocalDate.of(2027, 1, 15);

    // 0.0365 and 0.073 make the daily amounts round numbers: 5,000 earns 0.50 a day in the first tier
    private static final InterestRateSchedule SCHEDULE = schedule(LocalDate.of(2026, 12, 4), "2500", "0.0365", "0.073");

    @Test
    void eachTierEarnsOnlyOnTheSliceOfTheBalanceInsideIt() {
        List<InterestBreakdownLine> lines = calculate("6000.00", List.of(), List.of(SCHEDULE));

        assertThat(lines)
                .extracting(InterestBreakdownLine::getLowerLimit, InterestBreakdownLine::getAmount)
                .containsExactly(
                        tuple(new BigDecimal("0.00"), new BigDecimal("5.00")),
                        tuple(new BigDecimal("5000.00"), new BigDecimal("2.00"))
                );
        assertThat(lines).allSatisfy(line -> {
            assertThat(line.getSchedule()).isSameAs(SCHEDULE);
            assertThat(line.getStartDate()).isEqualTo(PERIOD_START);
            assertThat(line.getEndDate()).isEqualTo(PERIOD_END);
        });
    }

    @Test
    void aBalanceAtTheMinimumEarnsOnTheWholeBalance() {
        assertThat(calculate("2500.00", List.of(), List.of(SCHEDULE)))
                .extracting(InterestBreakdownLine::getAmount)
                .containsExactly(new BigDecimal("2.50"));
    }

    @Test
    void aBalanceOneCentBelowTheMinimumEarnsNothing() {
        assertThat(calculate("2499.99", List.of(), List.of(SCHEDULE))).isEmpty();
    }

    @Test
    void aBalanceExactlyOnATierBoundaryEarnsOnlyInTheLowerTier() {
        assertThat(calculate("5000.00", List.of(), List.of(SCHEDULE)))
                .extracting(InterestBreakdownLine::getLowerLimit, InterestBreakdownLine::getAmount)
                .containsExactly(tuple(new BigDecimal("0.00"), new BigDecimal("5.00")));
    }

    @Test
    void moneyInAndOutOnTheSameDayEarnsNothing() {
        List<LedgerEntry> entries = List.of(
                entry("2027-01-07T09:00:00Z", "10000.00"),
                entry("2027-01-07T17:00:00Z", "0.00")
        );

        assertThat(calculate("0.00", entries, List.of(SCHEDULE))).isEmpty();
    }

    @Test
    void theEndOfDayBalanceCountsFromTheDayOfTheEntry() {
        // 6,000 for 5 days (5 Jan - 9 Jan), then 4,000 for 5 days (10 Jan - 14 Jan)
        List<LedgerEntry> entries = List.of(entry("2027-01-10T08:00:00Z", "4000.00"));

        assertThat(calculate("6000.00", entries, List.of(SCHEDULE)))
                .extracting(InterestBreakdownLine::getLowerLimit, InterestBreakdownLine::getAmount)
                .containsExactly(
                        tuple(new BigDecimal("0.00"), new BigDecimal("4.50")),
                        tuple(new BigDecimal("5000.00"), new BigDecimal("1.00"))
                );
    }

    @Test
    void entriesWithTheSameTimestampEndTheDayOnTheLaterPostedOne() {
        LedgerEntry withdrawal = entry("2027-01-05T09:00:00Z", "0.00");
        LedgerEntry deposit = entry("2027-01-05T09:00:00Z", "2500.00");
        ReflectionTestUtils.setField(deposit, "id", 1L);
        ReflectionTestUtils.setField(withdrawal, "id", 2L);

        assertThat(calculate("0.00", List.of(withdrawal, deposit), List.of(SCHEDULE))).isEmpty();
    }

    @Test
    void entriesOutsideThePeriodAreIgnored() {
        List<LedgerEntry> entries = List.of(
                entry("2027-01-04T23:59:59Z", "999999.00"),
                entry("2027-01-15T00:00:00Z", "999999.00")
        );

        assertThat(calculate("2500.00", entries, List.of(SCHEDULE)))
                .extracting(InterestBreakdownLine::getAmount)
                .containsExactly(new BigDecimal("2.50"));
    }

    @Test
    void aRateChangeSplitsThePeriodIntoLinesWithTheirOwnDates() {
        InterestRateSchedule raised = schedule(LocalDate.of(2027, 1, 9), "2500", "0.073", "0.146");

        List<InterestBreakdownLine> lines = calculate("4000.00", List.of(), List.of(raised, SCHEDULE));

        assertThat(lines)
                .extracting(InterestBreakdownLine::getSchedule, InterestBreakdownLine::getStartDate, InterestBreakdownLine::getEndDate, InterestBreakdownLine::getAmount)
                .containsExactly(
                        tuple(SCHEDULE, PERIOD_START, LocalDate.of(2027, 1, 9), new BigDecimal("1.60")),
                        tuple(raised, LocalDate.of(2027, 1, 9), PERIOD_END, new BigDecimal("4.80"))
                );
    }

    @Test
    void daysBeforeTheFirstScheduleEarnNothing() {
        InterestRateSchedule first = schedule(LocalDate.of(2027, 1, 10), "2500", "0.0365", "0.073");

        assertThat(calculate("4000.00", List.of(), List.of(first)))
                .extracting(InterestBreakdownLine::getStartDate, InterestBreakdownLine::getEndDate, InterestBreakdownLine::getAmount)
                .containsExactly(tuple(LocalDate.of(2027, 1, 10), PERIOD_END, new BigDecimal("2.00")));
    }

    @Test
    void withoutAScheduleNothingIsEarned() {
        assertThat(calculate("100000.00", List.of(), List.of())).isEmpty();
    }

    @Test
    void aLeapYearPeriodStillDividesBy365() {
        // February 2028 has 29 days: 29 x 0.50 and 29 x 1.00
        List<InterestBreakdownLine> lines = InterestCalculator.calculateBreakdown(
                LocalDate.of(2028, 2, 1), LocalDate.of(2028, 3, 1), new BigDecimal("10000.00"), List.of(), List.of(SCHEDULE)
        );

        assertThat(lines)
                .extracting(InterestBreakdownLine::getAmount)
                .containsExactly(new BigDecimal("14.50"), new BigDecimal("29.00"));
    }

    @Test
    void eachLineIsRoundedDownOnItsOwn() {
        // one day of 60,000: 50,000 x 35% / 365 = 47.945... and 10,000 x 40% / 365 = 10.958...
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal("0.35"));
        rates.put(new BigDecimal("50000"), new BigDecimal("0.40"));
        InterestRateSchedule seedLike = InterestRateSchedule.createNew(CurrencyCode.TRY, LocalDate.of(2026, 12, 4), new BigDecimal("2500"), rates);

        List<InterestBreakdownLine> lines = InterestCalculator.calculateBreakdown(
                PERIOD_START, PERIOD_START.plusDays(1), new BigDecimal("60000.00"), List.of(), List.of(seedLike)
        );

        assertThat(lines)
                .extracting(InterestBreakdownLine::getAmount)
                .containsExactly(new BigDecimal("47.94"), new BigDecimal("10.95"));
    }

    @Test
    void aLineThatRoundsToZeroIsKept() {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal("0.0001"));
        InterestRateSchedule tiny = InterestRateSchedule.createNew(CurrencyCode.TRY, LocalDate.of(2026, 12, 4), new BigDecimal("1"), rates);

        assertThat(calculate("10.00", List.of(), List.of(tiny)))
                .extracting(InterestBreakdownLine::getAmount)
                .containsExactly(new BigDecimal("0.00"));
    }

    private static List<InterestBreakdownLine> calculate(String openingBalance, List<LedgerEntry> entries, List<InterestRateSchedule> schedules) {
        return InterestCalculator.calculateBreakdown(PERIOD_START, PERIOD_END, new BigDecimal(openingBalance), entries, schedules);
    }

    private static InterestRateSchedule schedule(LocalDate effectiveDate, String minimumBalance, String firstRate, String secondRate) {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal(firstRate));
        rates.put(new BigDecimal("5000"), new BigDecimal(secondRate));
        return InterestRateSchedule.createNew(CurrencyCode.TRY, effectiveDate, new BigDecimal(minimumBalance), rates);
    }

    private static LedgerEntry entry(String createdAt, String balanceAfter) {
        LedgerAccount ledgerAccount = LedgerAccount.createNew("1".repeat(32), LedgerAccountType.LIABILITY, CurrencyCode.TRY, BigDecimal.ZERO, null);
        BankTransaction transaction = BankTransaction.createNew(new BigDecimal("1.00"), CurrencyCode.TRY, TransactionType.DEPOSIT, "2".repeat(32), null);
        LedgerEntry entry = transaction.addEntry("3".repeat(32), new BigDecimal("1.00"), new BigDecimal(balanceAfter), EntryDirection.CREDIT, ledgerAccount);
        ReflectionTestUtils.setField(entry, "createdAt", Instant.parse(createdAt));
        return entry;
    }
}
