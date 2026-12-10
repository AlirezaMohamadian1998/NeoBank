package com.neobank.neobank.shared.money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ConfiguredAmountsTest {

    @Test
    void anAmountReadAsADoubleGetsItsCentsBack() {
        assertThat(ConfiguredAmounts.withCents(BigDecimal.valueOf(15000.0)).toPlainString()).isEqualTo("15000.00");
        assertThat(ConfiguredAmounts.withCents(new BigDecimal("750")).toPlainString()).isEqualTo("750.00");
    }

    @Test
    void moreThanTwoDecimalsAreKeptForValidationToReject() {
        assertThat(ConfiguredAmounts.withCents(new BigDecimal("0.001")).toPlainString()).isEqualTo("0.001");
    }

    @Test
    void everyAmountInAMapGetsItsCents() {
        Map<CurrencyCode, BigDecimal> amounts = ConfiguredAmounts.allWithCents(Map.of(
                CurrencyCode.USD, BigDecimal.valueOf(25.0),
                CurrencyCode.TRY, new BigDecimal("750.50")
        ));

        assertThat(amounts.get(CurrencyCode.USD).toPlainString()).isEqualTo("25.00");
        assertThat(amounts.get(CurrencyCode.TRY).toPlainString()).isEqualTo("750.50");
    }

    @Test
    void missingAmountsStayMissingForValidationToReport() {
        assertThat(ConfiguredAmounts.withCents(null)).isNull();
        assertThat(ConfiguredAmounts.allWithCents(null)).isNull();
    }
}
