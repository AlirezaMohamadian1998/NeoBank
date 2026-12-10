package com.neobank.neobank.savings;

import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

// USD has the seeded schedule from 2026-12-04; the tests add rate changes on 1 Jan, 1 Feb and 1 Mar 2027
@SpringBootTest
@ActiveProfiles("integration")
@Import(PostgresTestContainerConfiguration.class)
class InterestRateScheduleRepositoryIntegrationTest {

    @Autowired
    private InterestRateScheduleRepository interestRateScheduleRepository;

    private List<InterestRateSchedule> rateChanges;

    @BeforeEach
    void addRateChanges() {
        rateChanges = interestRateScheduleRepository.saveAll(List.of(
                usdSchedule(LocalDate.of(2027, 1, 1)),
                usdSchedule(LocalDate.of(2027, 2, 1)),
                usdSchedule(LocalDate.of(2027, 3, 1))
        ));
    }

    @AfterEach
    void removeRateChanges() {
        interestRateScheduleRepository.deleteAll(rateChanges);
    }

    @Test
    void aPeriodGetsTheScheduleInForceAtItsStartAndThoseTakingEffectInsideIt() {
        assertThat(effectiveDatesApplyingDuring(LocalDate.of(2027, 2, 10), LocalDate.of(2027, 3, 10)))
                .containsExactly(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 3, 1));
    }

    @Test
    void aScheduleTakingEffectOnThePeriodStartReplacesTheOneBefore() {
        assertThat(effectiveDatesApplyingDuring(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 20)))
                .containsExactly(LocalDate.of(2027, 1, 1));
    }

    @Test
    void aScheduleTakingEffectOnThePeriodEndIsLeftOut() {
        assertThat(effectiveDatesApplyingDuring(LocalDate.of(2027, 1, 10), LocalDate.of(2027, 2, 1)))
                .containsExactly(LocalDate.of(2027, 1, 1));
    }

    @Test
    void aPeriodStartingBeforeTheFirstScheduleGetsOnlyThoseTakingEffectInsideIt() {
        assertThat(effectiveDatesApplyingDuring(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 12, 20)))
                .containsExactly(LocalDate.of(2026, 12, 4));
        assertThat(effectiveDatesApplyingDuring(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)))
                .isEmpty();
    }

    @Test
    void otherCurrenciesAreLeftOut() {
        assertThat(interestRateScheduleRepository.findApplyingDuring(CurrencyCode.TRY, LocalDate.of(2027, 2, 10), LocalDate.of(2027, 3, 10)))
                .extracting(InterestRateSchedule::getEffectiveDate)
                .containsExactly(LocalDate.of(2026, 12, 4));
    }

    private List<LocalDate> effectiveDatesApplyingDuring(LocalDate periodStart, LocalDate periodEnd) {
        return interestRateScheduleRepository.findApplyingDuring(CurrencyCode.USD, periodStart, periodEnd).stream()
                .map(InterestRateSchedule::getEffectiveDate)
                .toList();
    }

    private static InterestRateSchedule usdSchedule(LocalDate effectiveDate) {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal("0.0100"));
        return InterestRateSchedule.createNew(CurrencyCode.USD, effectiveDate, new BigDecimal("250"), rates);
    }
}
