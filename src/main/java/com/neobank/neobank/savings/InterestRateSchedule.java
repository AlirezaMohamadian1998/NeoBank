package com.neobank.neobank.savings;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.money.Money;
import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "savings_interest_rate_schedules")
public class InterestRateSchedule extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private CurrencyCode currency;

    @Column(nullable = false, updatable = false)
    private LocalDate effectiveDate;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal minimumBalance;

    @ElementCollection
    @CollectionTable(name = "savings_interest_tiers", joinColumns = @JoinColumn(name = "schedule_id"))
    @OrderBy("lowerLimit")
    private List<InterestTier> tiers = new ArrayList<>();

    public static InterestRateSchedule createNew(
            CurrencyCode currency,
            LocalDate effectiveDate,
            BigDecimal minimumBalance,
            SortedMap<BigDecimal, BigDecimal> annualRatesByLowerLimit
    ) {
        if(currency == null) {
            throw new IllegalArgumentException("Currency cannot be null");
        }

        if(effectiveDate == null) {
            throw new IllegalArgumentException("Effective date cannot be null");
        }

        if(minimumBalance == null || minimumBalance.signum() <= 0) {
            throw new IllegalArgumentException("Minimum balance must be greater than zero");
        }

        if(Money.hasFractionalCents(minimumBalance)) {
            throw new IllegalArgumentException("Minimum balance must not have more than 2 decimal places");
        }

        if(annualRatesByLowerLimit == null || annualRatesByLowerLimit.isEmpty()) {
            throw new IllegalArgumentException("A schedule needs at least one tier");
        }

        if(annualRatesByLowerLimit.firstKey().signum() != 0) {
            throw new IllegalArgumentException("The first tier must start at zero");
        }

        InterestRateSchedule schedule = new InterestRateSchedule();
        schedule.currency = currency;
        schedule.effectiveDate = effectiveDate;
        schedule.minimumBalance = minimumBalance.setScale(2, RoundingMode.UNNECESSARY);

        annualRatesByLowerLimit.forEach((lowerLimit, annualRate) ->
                schedule.tiers.add(InterestTier.createNew(lowerLimit, annualRate))
        );

        return schedule;
    }

    public List<InterestTier> getTiers() {
        return Collections.unmodifiableList(tiers);
    }

    // what one Daily Balance would earn in a full year, per tier (keyed by lower limit); empty below the minimum
    public Map<BigDecimal, BigDecimal> getAnnualInterestByTier(BigDecimal dailyBalance) {
        if(dailyBalance.compareTo(minimumBalance) < 0) {
            return Map.of();
        }

        Map<BigDecimal, BigDecimal> annualInterestByTier = new LinkedHashMap<>();

        for(int i = 0; i < tiers.size(); i++) {
            InterestTier tier = tiers.get(i);

            if(dailyBalance.compareTo(tier.getLowerLimit()) <= 0) {
                break;
            }

            BigDecimal balanceInTier = (i + 1 < tiers.size() ? dailyBalance.min(tiers.get(i + 1).getLowerLimit()) : dailyBalance)
                    .subtract(tier.getLowerLimit());

            annualInterestByTier.put(tier.getLowerLimit(), balanceInTier.multiply(tier.getAnnualRate()));
        }

        return annualInterestByTier;
    }

    public Optional<InterestTier> findTier(BigDecimal lowerLimit) {
        return tiers.stream()
                .filter(tier -> tier.getLowerLimit().compareTo(lowerLimit) == 0)
                .findFirst();
    }
}
