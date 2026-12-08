package com.neobank.neobank.transaction;

import com.neobank.neobank.fx.AmountTooSmallException;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FxInfoTest {

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void blankLockIdIsRejected(String lockId) {
        Set<FxRate> rates = Set.of(
                FxRate.createNew(
                        CurrencyContext.REQUEST,
                        CurrencyCode.USD,
                        BigDecimal.ONE
                ),
                FxRate.createNew(
                        CurrencyContext.SOURCE,
                        CurrencyCode.USD,
                        BigDecimal.ONE
                ),
                FxRate.createNew(
                        CurrencyContext.DESTINATION,
                        CurrencyCode.TRY,
                        new BigDecimal("40.00")
                )
        );

        assertThatThrownBy(() -> FxInfo.createNew(lockId, rates))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Lock ID cannot be blank.");
    }

    @Test
    void convertRoundsHalfEvenToTwoDecimalPlaces() {
        FxInfo fxInfo = tryToUsdFxInfo();

        assertThat(fxInfo.convert(new BigDecimal("1.00"), CurrencyContext.DESTINATION))
                .isEqualByComparingTo("0.02")
                .hasScaleOf(2);
    }

    @Test
    void amountThatConvertsToZeroIsRejectedWithTheTargetCurrency() {
        FxInfo fxInfo = tryToUsdFxInfo();

        assertThatThrownBy(() -> fxInfo.convert(new BigDecimal("0.01"), CurrencyContext.DESTINATION))
                .isInstanceOf(AmountTooSmallException.class)
                .hasMessage("The converted amount is too small to represent in USD");
    }

    private static FxInfo tryToUsdFxInfo() {
        return FxInfo.createNew(
                "lock-id",
                Set.of(
                        FxRate.createNew(CurrencyContext.REQUEST, CurrencyCode.TRY, BigDecimal.ONE),
                        FxRate.createNew(CurrencyContext.SOURCE, CurrencyCode.TRY, BigDecimal.ONE),
                        FxRate.createNew(CurrencyContext.DESTINATION, CurrencyCode.USD, new BigDecimal("0.025"))
                )
        );
    }
}
