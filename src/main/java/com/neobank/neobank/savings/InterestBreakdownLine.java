package com.neobank.neobank.savings;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

// one Tier of one Interest Rate Schedule over the days it applied; endDate is exclusive like an Interest Period's end
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class InterestBreakdownLine {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "schedule_id", nullable = false, updatable = false)
    private InterestRateSchedule schedule;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal lowerLimit;

    @Column(nullable = false, updatable = false)
    private LocalDate startDate;

    @Column(nullable = false, updatable = false)
    private LocalDate endDate;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    public static InterestBreakdownLine createNew(
            InterestRateSchedule schedule,
            BigDecimal lowerLimit,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal amount
    ) {
        if(schedule == null || lowerLimit == null || !schedule.hasTierStartingAt(lowerLimit)) {
            throw new IllegalArgumentException("A breakdown line must name a tier of its schedule");
        }

        if(startDate == null || endDate == null || !startDate.isBefore(endDate)) {
            throw new IllegalArgumentException("A breakdown line's start date must be before its end date");
        }

        if(amount == null || amount.signum() < 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("A breakdown line's amount must be non-negative with at most 2 decimal places");
        }

        return new InterestBreakdownLine(
                schedule,
                lowerLimit.setScale(2, RoundingMode.UNNECESSARY),
                startDate,
                endDate,
                amount.setScale(2, RoundingMode.UNNECESSARY)
        );
    }

    public BigDecimal getAnnualRate() {
        return schedule.getTiers().stream()
                .filter(tier -> tier.getLowerLimit().compareTo(lowerLimit) == 0)
                .findFirst()
                .orElseThrow()
                .getAnnualRate();
    }
}
