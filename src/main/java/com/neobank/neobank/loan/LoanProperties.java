package com.neobank.neobank.loan;

import com.neobank.neobank.shared.money.ConfiguredAmounts;
import com.neobank.neobank.shared.money.CurrencyCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "loan")
@Validated
public record LoanProperties(
        @Min(1)
        int minTermMonths,

        @Min(1)
        int maxTermMonths,

        @Min(1)
        int maxActiveLoans,

        @Min(0)
        int lateFeeGraceDays,

        @NotNull
        @DecimalMin("0")
        @DecimalMax(value = "1", inclusive = false)
        @Digits(integer = 1, fraction = 4)
        BigDecimal penaltyInterestMargin,

        @NotNull
        Map<CurrencyCode, @Valid @NotNull CurrencyLoanTerms> currencies
) {

    public LoanProperties {
        currencies = currencies == null ? null : Map.copyOf(currencies);
    }

    @AssertTrue(message = "loan.min-term-months must not exceed loan.max-term-months")
    public boolean isTermRangeValid() {
        return minTermMonths <= maxTermMonths;
    }

    @AssertTrue(message = "loan.currencies must define terms for every currency")
    public boolean isEveryCurrencyConfigured() {
        return currencies == null || currencies.keySet().containsAll(EnumSet.allOf(CurrencyCode.class));
    }

    @AssertTrue(message = "the last rate band of every currency must reach loan.max-term-months")
    public boolean isEveryTermCoveredByARateBand() {
        return currencies == null || currencies.values().stream()
                .filter(terms -> terms != null && terms.rateBands() != null && !terms.rateBands().isEmpty())
                .allMatch(terms -> terms.rateBands().getLast().maxTermMonths() >= maxTermMonths);
    }

    public BigDecimal getMinPrincipal(CurrencyCode currency) {
        return getCurrencyLoanTerms(currency).minPrincipal();
    }

    public BigDecimal getMaxPrincipal(CurrencyCode currency) {
        return getCurrencyLoanTerms(currency).maxPrincipal();
    }

    public BigDecimal getLateFee(CurrencyCode currency) {
        return getCurrencyLoanTerms(currency).lateFee();
    }

    public BigDecimal getAnnualInterestRate(CurrencyCode currency, int termMonths) {
        return getCurrencyLoanTerms(currency).rateBands().stream()
                .filter(band -> termMonths <= band.maxTermMonths())
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No rate band covers a term of " + termMonths + " months"))
                .annualInterestRate();
    }

    private CurrencyLoanTerms getCurrencyLoanTerms(CurrencyCode currency) {
        CurrencyLoanTerms terms = currencies.get(currency);

        if(terms == null) {
            throw new IllegalStateException("No loan terms configured for currency " + currency);
        }

        return terms;
    }

    record CurrencyLoanTerms(
            @NotNull @Positive @Digits(integer = 17, fraction = 2)
            BigDecimal minPrincipal,

            @NotNull @Positive @Digits(integer = 17, fraction = 2)
            BigDecimal maxPrincipal,

            @NotNull @Positive @Digits(integer = 17, fraction = 2)
            BigDecimal lateFee,

            @NotEmpty
            List<@Valid @NotNull RateBand> rateBands
    ) {

        public CurrencyLoanTerms {
            minPrincipal = ConfiguredAmounts.withCents(minPrincipal);
            maxPrincipal = ConfiguredAmounts.withCents(maxPrincipal);
            lateFee = ConfiguredAmounts.withCents(lateFee);
            rateBands = rateBands == null ? null : List.copyOf(rateBands);
        }

        @AssertTrue(message = "min principal must not exceed max principal")
        public boolean isPrincipalRangeValid() {
            return minPrincipal == null || maxPrincipal == null || minPrincipal.compareTo(maxPrincipal) <= 0;
        }

        @AssertTrue(message = "rate bands must be in ascending order of max term")
        public boolean isRateBandOrderAscending() {
            if(rateBands == null) {
                return true;
            }

            for(int i = 1; i < rateBands.size(); i++) {
                if(rateBands.get(i).maxTermMonths() <= rateBands.get(i - 1).maxTermMonths()) {
                    return false;
                }
            }

            return true;
        }
    }

    record RateBand(
            @Min(1)
            int maxTermMonths,

            @NotNull
            @DecimalMin(value = "0", inclusive = false)
            @DecimalMax(value = "1", inclusive = false)
            @Digits(integer = 1, fraction = 4)
            BigDecimal annualInterestRate
    ) {
    }
}
