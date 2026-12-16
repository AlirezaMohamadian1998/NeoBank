package com.neobank.neobank.savings;

import com.neobank.neobank.shared.money.Money;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class InterestTier {

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal lowerLimit;

    @Column(nullable = false, updatable = false, precision = 6, scale = 4)
    private BigDecimal annualRate;

    static InterestTier createNew(BigDecimal lowerLimit, BigDecimal annualRate) {
        if(lowerLimit == null || lowerLimit.signum() < 0 || Money.hasFractionalCents(lowerLimit)) {
            throw new IllegalArgumentException("Tier lower limit must be non-negative with at most 2 decimal places");
        }

        if(annualRate == null || annualRate.signum() < 0 || annualRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Annual rate must be at least 0 and below 1");
        }

        if(annualRate.stripTrailingZeros().scale() > 4) {
            throw new IllegalArgumentException("Annual rate must not have more than 4 decimal places");
        }

        return new InterestTier(
                lowerLimit.setScale(2, RoundingMode.UNNECESSARY),
                annualRate.setScale(4, RoundingMode.UNNECESSARY)
        );
    }
}
