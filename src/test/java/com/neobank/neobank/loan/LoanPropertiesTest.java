package com.neobank.neobank.loan;

import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void bindsTermsForEveryCurrency() {
        contextRunner
                .withPropertyValues(validProperties())
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    LoanProperties properties = context.getBean(LoanProperties.class);

                    assertThat(properties.minTermMonths()).isEqualTo(6);
                    assertThat(properties.maxTermMonths()).isEqualTo(60);
                    assertThat(properties.maxActiveLoans()).isEqualTo(2);
                    assertThat(properties.getMinPrincipal(CurrencyCode.TRY)).isEqualByComparingTo("500.00");
                    assertThat(properties.getMaxPrincipal(CurrencyCode.TRY)).isEqualByComparingTo("50000.00");
                    assertThat(properties.getLateFee(CurrencyCode.TRY)).isEqualByComparingTo("25.00");
                    assertThat(properties.lateFeeGraceDays()).isEqualTo(5);
                    assertThat(properties.penaltyInterestMargin()).isEqualByComparingTo("0.05");
                });
    }

    @Test
    void failsWhenALateFeeIsNotPositive() {
        assertFailsWith("loan.currencies.USD.late-fee=0", "lateFee");
    }

    @Test
    void failsWhenTheGraceDaysAreNegative() {
        assertFailsWith("loan.late-fee-grace-days=-1", "lateFeeGraceDays");
    }

    @Test
    void failsWhenThePenaltyMarginIsNotBelowOne() {
        assertFailsWith("loan.penalty-interest-margin=1", "penaltyInterestMargin");
        assertFailsWith("loan.penalty-interest-margin=-0.01", "penaltyInterestMargin");
    }

    @ParameterizedTest
    @CsvSource({
            "6, 0.0999",
            "12, 0.0999",
            "13, 0.1299",
            "36, 0.1299",
            "37, 0.1499",
            "60, 0.1499"
    })
    void rateComesFromTheFirstBandThatCoversTheTerm(int termMonths, String expectedRate) {
        contextRunner
                .withPropertyValues(validProperties())
                .run(context -> assertThat(context.getBean(LoanProperties.class).getAnnualInterestRate(CurrencyCode.USD, termMonths))
                        .isEqualByComparingTo(expectedRate));
    }

    @Test
    void termBeyondTheLastBandHasNoRate() {
        contextRunner
                .withPropertyValues(validProperties())
                .run(context -> assertThatThrownBy(() -> context.getBean(LoanProperties.class).getAnnualInterestRate(CurrencyCode.USD, 61))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("61"));
    }

    @Test
    void failsWhenACurrencyIsMissing() {
        List<String> properties = new ArrayList<>(List.of(validProperties()));
        properties.removeIf(property -> property.startsWith("loan.currencies.GBP."));

        contextRunner
                .withPropertyValues(properties.toArray(String[]::new))
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .hasMessageContaining("every currency"));
    }

    @Test
    void failsWhenTheSectionIsMissing() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void failsWhenMinTermExceedsMaxTerm() {
        assertFailsWith("loan.min-term-months=61", "loan.min-term-months");
    }

    @Test
    void failsWhenMaxActiveLoansIsZero() {
        assertFailsWith("loan.max-active-loans=0", "maxActiveLoans");
    }

    @Test
    void failsWhenMinPrincipalExceedsMaxPrincipal() {
        assertFailsWith("loan.currencies.USD.min-principal=60000.00", "min principal");
    }

    @Test
    void failsWhenAPrincipalHasMoreThanTwoDecimals() {
        assertFailsWith("loan.currencies.USD.min-principal=500.001", "minPrincipal");
    }

    @Test
    void failsWhenRateBandsAreNotAscending() {
        assertFailsWith("loan.currencies.USD.rate-bands[1].max-term-months=12", "ascending");
    }

    @Test
    void failsWhenTheLastRateBandDoesNotReachTheMaxTerm() {
        assertFailsWith("loan.currencies.USD.rate-bands[2].max-term-months=48", "loan.max-term-months");
    }

    @Test
    void failsWhenARateIsNotBetweenZeroAndOne() {
        assertFailsWith("loan.currencies.USD.rate-bands[0].annual-interest-rate=0", "annualInterestRate");
        assertFailsWith("loan.currencies.USD.rate-bands[0].annual-interest-rate=1", "annualInterestRate");
    }

    @Test
    void failsWhenARateHasMoreThanFourDecimals() {
        assertFailsWith("loan.currencies.USD.rate-bands[0].annual-interest-rate=0.09999", "annualInterestRate");
    }

    private void assertFailsWith(String override, String expectedMessagePart) {
        contextRunner
                .withPropertyValues(validProperties())
                .withPropertyValues(override)
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .hasMessageContaining(expectedMessagePart));
    }

    private static String[] validProperties() {
        List<String> properties = new ArrayList<>(List.of(
                "loan.min-term-months=6",
                "loan.max-term-months=60",
                "loan.max-active-loans=2",
                "loan.late-fee-grace-days=5",
                "loan.penalty-interest-margin=0.05"
        ));

        for(CurrencyCode currency : CurrencyCode.values()) {
            String prefix = "loan.currencies." + currency + ".";
            properties.add(prefix + "min-principal=500.00");
            properties.add(prefix + "max-principal=50000.00");
            properties.add(prefix + "late-fee=25.00");
            properties.add(prefix + "rate-bands[0].max-term-months=12");
            properties.add(prefix + "rate-bands[0].annual-interest-rate=0.0999");
            properties.add(prefix + "rate-bands[1].max-term-months=36");
            properties.add(prefix + "rate-bands[1].annual-interest-rate=0.1299");
            properties.add(prefix + "rate-bands[2].max-term-months=60");
            properties.add(prefix + "rate-bands[2].annual-interest-rate=0.1499");
        }

        return properties.toArray(String[]::new);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(LoanProperties.class)
    static class PropertiesConfiguration {
    }
}
