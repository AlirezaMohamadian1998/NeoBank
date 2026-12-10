package com.neobank.neobank.savings;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest
@ActiveProfiles("integration")
@Import(PostgresTestContainerConfiguration.class)
class InterestPersistenceIntegrationTest extends TransactionIntegrationTestSupport {

    private static final LocalDate PERIOD_START = LocalDate.of(2027, 1, 5);
    private static final LocalDate PERIOD_END = LocalDate.of(2027, 2, 5);

    @Autowired
    private InterestRateScheduleRepository interestRateScheduleRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private Account savingsAccount;

    @BeforeEach
    void openSavingsAccount() {
        savingsAccount = accountRepository.save(Account.createNew(
                "12345678900988", "7f3c8a21d9e64b5fa2c17e9084bd6a32", null, AccountType.SAVINGS, customer, CurrencyCode.TRY
        ));
    }

    @Test
    void everyCurrencyHasASeededTieredSchedule() {
        transactionTemplate.executeWithoutResult(status -> {
            List<InterestRateSchedule> schedules = interestRateScheduleRepository.findAll();

            assertThat(schedules).extracting(InterestRateSchedule::getCurrency).containsExactlyInAnyOrder(CurrencyCode.values());

            InterestRateSchedule trySchedule = schedules.stream().filter(schedule -> schedule.getCurrency() == CurrencyCode.TRY).findFirst().orElseThrow();
            assertThat(trySchedule.getEffectiveDate()).isEqualTo(LocalDate.of(2026, 12, 4));
            assertThat(trySchedule.getMinimumBalance()).isEqualTo(new BigDecimal("2500.00"));
            assertThat(trySchedule.getTiers())
                    .extracting(InterestTier::getLowerLimit, InterestTier::getAnnualRate)
                    .containsExactly(
                            tuple(new BigDecimal("0.00"), new BigDecimal("0.3500")),
                            tuple(new BigDecimal("50000.00"), new BigDecimal("0.4000")),
                            tuple(new BigDecimal("250000.00"), new BigDecimal("0.4500"))
                    );

            InterestRateSchedule usdSchedule = schedules.stream().filter(schedule -> schedule.getCurrency() == CurrencyCode.USD).findFirst().orElseThrow();
            assertThat(usdSchedule.getMinimumBalance()).isEqualTo(new BigDecimal("250.00"));
            assertThat(usdSchedule.getTiers())
                    .extracting(InterestTier::getLowerLimit, InterestTier::getAnnualRate)
                    .containsExactly(
                            tuple(new BigDecimal("0.00"), new BigDecimal("0.0050")),
                            tuple(new BigDecimal("10000.00"), new BigDecimal("0.0150"))
                    );
        });
    }

    @Test
    void periodWithItsBreakdownAndTransactionIsPersisted() {
        BankTransaction transaction = bankTransactionRepository.save(interestTransaction("13.00"));
        Long periodId = savePeriod(new BigDecimal("12.34"), new BigDecimal("0.66"), transaction).getId();

        transactionTemplate.executeWithoutResult(status -> {
            InterestPeriod reloaded = interestPeriodRepository.findById(periodId).orElseThrow();

            assertThat(reloaded.getAccount().getId()).isEqualTo(savingsAccount.getId());
            assertThat(reloaded.getPeriodStart()).isEqualTo(PERIOD_START);
            assertThat(reloaded.getPeriodEnd()).isEqualTo(PERIOD_END);
            assertThat(reloaded.getTransaction().getId()).isEqualTo(transaction.getId());
            assertThat(reloaded.getAmount()).isEqualTo(new BigDecimal("13.00"));
            assertThat(reloaded.getLines())
                    .extracting(InterestBreakdownLine::getLowerLimit, InterestBreakdownLine::getStartDate, InterestBreakdownLine::getEndDate, InterestBreakdownLine::getAmount)
                    .containsExactly(
                            tuple(new BigDecimal("0.00"), PERIOD_START, PERIOD_END, new BigDecimal("12.34")),
                            tuple(new BigDecimal("50000.00"), PERIOD_START, PERIOD_END, new BigDecimal("0.66"))
                    );
        });
    }

    @Test
    void zeroPeriodIsPersistedWithoutATransaction() {
        Long periodId = interestPeriodRepository.save(
                InterestPeriod.createNew(savingsAccount, PERIOD_START, PERIOD_END, List.of(), null)
        ).getId();

        InterestPeriod reloaded = interestPeriodRepository.findById(periodId).orElseThrow();

        assertThat(reloaded.getTransaction()).isNull();
    }

    @Test
    void aPeriodIsPaidOnlyOnce() {
        interestPeriodRepository.save(InterestPeriod.createNew(savingsAccount, PERIOD_START, PERIOD_END, List.of(), null));

        assertThatThrownBy(() -> interestPeriodRepository.save(
                InterestPeriod.createNew(savingsAccount, PERIOD_START, PERIOD_END.plusDays(1), List.of(), null)
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    private InterestPeriod savePeriod(BigDecimal firstTierAmount, BigDecimal secondTierAmount, BankTransaction transaction) {
        return transactionTemplate.execute(status -> {
            InterestRateSchedule trySchedule = interestRateScheduleRepository.findAll().stream()
                    .filter(schedule -> schedule.getCurrency() == CurrencyCode.TRY)
                    .findFirst().orElseThrow();

            return interestPeriodRepository.save(InterestPeriod.createNew(
                    savingsAccount, PERIOD_START, PERIOD_END,
                    List.of(
                            InterestBreakdownLine.createNew(trySchedule, BigDecimal.ZERO, PERIOD_START, PERIOD_END, firstTierAmount),
                            InterestBreakdownLine.createNew(trySchedule, new BigDecimal("50000.00"), PERIOD_START, PERIOD_END, secondTierAmount)
                    ),
                    transaction
            ));
        });
    }

    private static BankTransaction interestTransaction(String amount) {
        return BankTransaction.createNew(new BigDecimal(amount), CurrencyCode.TRY, TransactionType.SAVINGS_INTEREST, "b".repeat(32), null);
    }
}
