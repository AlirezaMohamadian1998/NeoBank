package com.neobank.neobank.savings;

import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class InterestRateScheduleTest {

    private static final LocalDate EFFECTIVE_DATE = LocalDate.of(2026, 12, 4);

    @Test
    void tiersAreOrderedByLowerLimit() {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(new BigDecimal("50000"), new BigDecimal("0.40"));
        rates.put(BigDecimal.ZERO, new BigDecimal("0.35"));

        InterestRateSchedule schedule = InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal("2500"), rates);

        assertThat(schedule.getCurrency()).isEqualTo(CurrencyCode.TRY);
        assertThat(schedule.getEffectiveDate()).isEqualTo(EFFECTIVE_DATE);
        assertThat(schedule.getMinimumBalance()).isEqualTo(new BigDecimal("2500.00"));
        assertThat(schedule.getTiers())
                .extracting(InterestTier::getLowerLimit, InterestTier::getAnnualRate)
                .containsExactly(
                        tuple(new BigDecimal("0.00"), new BigDecimal("0.3500")),
                        tuple(new BigDecimal("50000.00"), new BigDecimal("0.4000"))
                );
        assertThatThrownBy(() -> schedule.getTiers().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "0.001"})
    void minimumBalanceMustBePositiveWithAtMostTwoDecimals(String minimumBalance) {
        assertThatThrownBy(() -> InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal(minimumBalance), oneTier("0.35")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void scheduleNeedsATier() {
        assertThatThrownBy(() -> InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal("2500"), new TreeMap<>()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A schedule needs at least one tier");
    }

    @Test
    void firstTierMustStartAtZero() {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(new BigDecimal("2500"), new BigDecimal("0.35"));

        assertThatThrownBy(() -> InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal("2500"), rates))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The first tier must start at zero");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "1", "1.5", "0.12345"})
    void annualRateMustBeFromZeroToBelowOneWithAtMostFourDecimals(String annualRate) {
        assertThatThrownBy(() -> InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal("2500"), oneTier(annualRate)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aZeroRateTierIsAllowed() {
        InterestRateSchedule schedule = InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal("2500"), oneTier("0"));

        assertThat(schedule.getTiers().getFirst().getAnnualRate()).isEqualTo(new BigDecimal("0.0000"));
    }

    @Test
    void tierLowerLimitMustHaveAtMostTwoDecimals() {
        TreeMap<BigDecimal, BigDecimal> rates = oneTier("0.35");
        rates.put(new BigDecimal("100.001"), new BigDecimal("0.40"));

        assertThatThrownBy(() -> InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal("2500"), rates))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void scheduleKnowsWhichTiersItHas() {
        InterestRateSchedule schedule = InterestRateSchedule.createNew(CurrencyCode.TRY, EFFECTIVE_DATE, new BigDecimal("2500"), oneTier("0.35"));

        assertThat(schedule.findTier(new BigDecimal("0.00"))).map(InterestTier::getAnnualRate).contains(new BigDecimal("0.3500"));
        assertThat(schedule.findTier(new BigDecimal("50000"))).isEmpty();
    }

    @Test
    void aTierWithoutALowerLimitIsRejected() {
        assertThatThrownBy(() -> InterestTier.createNew(null, new BigDecimal("0.35")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static TreeMap<BigDecimal, BigDecimal> oneTier(String annualRate) {
        TreeMap<BigDecimal, BigDecimal> rates = new TreeMap<>();
        rates.put(BigDecimal.ZERO, new BigDecimal(annualRate));
        return rates;
    }
}
