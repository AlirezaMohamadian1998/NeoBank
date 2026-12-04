package com.neobank.neobank.savings;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class InterestPeriodTest {

    private static final LocalDate PERIOD_START = LocalDate.of(2027, 1, 5);
    private static final LocalDate PERIOD_END = LocalDate.of(2027, 2, 5);

    private final Account savingsAccount = account(AccountType.SAVINGS, CurrencyCode.TRY);
    private final InterestRateSchedule schedule = schedule(CurrencyCode.TRY);
    private static final BigDecimal FIRST_TIER = BigDecimal.ZERO;
    private static final BigDecimal SECOND_TIER = new BigDecimal("50000");

    @Test
    void periodAmountIsTheSumOfItsLines() {
        InterestPeriod period = InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(
                        InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_END, new BigDecimal("12.34")),
                        InterestBreakdownLine.createNew(schedule, SECOND_TIER, PERIOD_START, PERIOD_END, new BigDecimal("0.66"))
                ),
                transaction("13.00", CurrencyCode.TRY, TransactionType.SAVINGS_INTEREST)
        );

        assertThat(period.getAmount()).isEqualTo(new BigDecimal("13.00"));
        assertThat(period.getLines()).extracting(InterestBreakdownLine::getLowerLimit)
                .containsExactly(new BigDecimal("0.00"), new BigDecimal("50000.00"));
        assertThatThrownBy(() -> period.getLines().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void aZeroPeriodHasNoTransaction() {
        InterestPeriod period = InterestPeriod.createNew(savingsAccount, PERIOD_START, PERIOD_END, List.of(), null);

        assertThat(period.getAmount()).isEqualTo(new BigDecimal("0.00"));
        assertThat(period.getTransaction()).isNull();
    }

    @Test
    void aLineThatRoundedToZeroKeepsThePeriodWithoutATransaction() {
        InterestPeriod period = InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_END, BigDecimal.ZERO)),
                null
        );

        assertThat(period.getAmount()).isEqualTo(new BigDecimal("0.00"));
        assertThat(period.getLines()).hasSize(1);
    }

    @Test
    void aPositivePeriodNeedsATransaction() {
        assertThatThrownBy(() -> InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_END, new BigDecimal("1.00"))),
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A transaction is required exactly when interest is paid");
    }

    @Test
    void aZeroPeriodRejectsATransaction() {
        assertThatThrownBy(() -> InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END, List.of(),
                transaction("1.00", CurrencyCode.TRY, TransactionType.SAVINGS_INTEREST)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A transaction is required exactly when interest is paid");
    }

    @Test
    void transactionMustBeSavingsInterest() {
        assertThatThrownBy(() -> InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_END, new BigDecimal("1.00"))),
                transaction("1.00", CurrencyCode.TRY, TransactionType.DEPOSIT)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Interest transaction must be of type SAVINGS_INTEREST");
    }

    @Test
    void transactionMustMatchTheTotalAndTheAccountCurrency() {
        List<InterestBreakdownLine> breakdown = List.of(InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_END, new BigDecimal("1.00")));

        assertThatThrownBy(() -> InterestPeriod.createNew(savingsAccount, PERIOD_START, PERIOD_END, breakdown,
                transaction("1.01", CurrencyCode.TRY, TransactionType.SAVINGS_INTEREST)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> InterestPeriod.createNew(savingsAccount, PERIOD_START, PERIOD_END, breakdown,
                transaction("1.00", CurrencyCode.USD, TransactionType.SAVINGS_INTEREST)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void interestIsOnlyPaidOnASavingsAccount() {
        assertThatThrownBy(() -> InterestPeriod.createNew(account(AccountType.CURRENT, CurrencyCode.TRY), PERIOD_START, PERIOD_END, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Interest is only paid on a savings account");
    }

    @Test
    void periodStartMustBeBeforeThePeriodEnd() {
        assertThatThrownBy(() -> InterestPeriod.createNew(savingsAccount, PERIOD_END, PERIOD_END, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Period start must be before the period end");
    }

    @Test
    void lineDatesMustLieWithinThePeriod() {
        assertThatThrownBy(() -> InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START.minusDays(1), PERIOD_END, BigDecimal.ZERO)),
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A breakdown line's dates must lie within the period");

        assertThatThrownBy(() -> InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_END.plusDays(1), BigDecimal.ZERO)),
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A breakdown line's dates must lie within the period");
    }

    @Test
    void lineTierMustBeInTheAccountCurrency() {
        InterestRateSchedule usdSchedule = schedule(CurrencyCode.USD);

        assertThatThrownBy(() -> InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(InterestBreakdownLine.createNew(usdSchedule, FIRST_TIER, PERIOD_START, PERIOD_END, BigDecimal.ZERO)),
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A breakdown line's tier must be in the account currency");
    }

    @Test
    void lineStartDateMustBeBeforeItsEndDate() {
        assertThatThrownBy(() -> InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_START, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A breakdown line's start date must be before its end date");
    }

    @Test
    void lineMustNameATierOfItsSchedule() {
        assertThatThrownBy(() -> InterestPeriod.createNew(
                savingsAccount, PERIOD_START, PERIOD_END,
                List.of(InterestBreakdownLine.createNew(schedule, new BigDecimal("10000"), PERIOD_START, PERIOD_END, BigDecimal.ZERO)),
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A breakdown line must name a tier of its schedule");
    }

    @Test
    void lineAmountMustBeNonNegativeWithAtMostTwoDecimals() {
        for(String amount : List.of("-0.01", "0.001")) {
            assertThatThrownBy(() -> InterestPeriod.createNew(
                    savingsAccount, PERIOD_START, PERIOD_END,
                    List.of(InterestBreakdownLine.createNew(schedule, FIRST_TIER, PERIOD_START, PERIOD_END, new BigDecimal(amount))),
                    null
            ))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static Account account(AccountType type, CurrencyCode currency) {
        return Account.createNew("12345678901234", "0123456789abcdef0123456789abcdef", null, type, mock(Customer.class), currency);
    }

    private static InterestRateSchedule schedule(CurrencyCode currency) {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal("0.35"));
        rates.put(new BigDecimal("50000"), new BigDecimal("0.40"));
        return InterestRateSchedule.createNew(currency, LocalDate.of(2026, 12, 4), new BigDecimal("2500"), rates);
    }

    private static BankTransaction transaction(String amount, CurrencyCode currency, TransactionType type) {
        return BankTransaction.createNew(new BigDecimal(amount), currency, type, "b".repeat(32), null);
    }
}
