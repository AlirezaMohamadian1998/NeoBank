package com.neobank.neobank.transaction;

import com.neobank.neobank.fx.AmountTooSmallException;
import com.neobank.neobank.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.Set;

@Entity
@Getter
@Table(name = "fx_info")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FxInfo extends BaseEntity {

    @Column(updatable = false, length = 36)
    private String lockId;

    @ElementCollection
    @CollectionTable(
            name = "fx_rates",
            joinColumns = @JoinColumn(name = "fx_info_id"),
            uniqueConstraints = @UniqueConstraint(
                    columnNames = {"fx_info_id", "currency_context"}
            )
    )
    private Set<FxRate> rates = new HashSet<>();

    public Set<FxRate> getRates() {
        return Set.copyOf(rates);
    }

    public static FxInfo createNew(
            String lockId,
            Set<FxRate> rates
    ) {
        if(lockId != null && lockId.isBlank()) {
            throw new IllegalArgumentException("Lock ID cannot be blank.");
        }

        if(rates == null) {
            throw new IllegalArgumentException("Rates must not be null");
        }

        if(rates.size() != 3) {
            throw new IllegalArgumentException("FX rates must have exactly 3 elements, one for each REQUEST, SOURCE and DESTINATION");
        }

        rates.forEach(fxRate -> {
            if(fxRate == null) {
                throw new IllegalArgumentException("None of the elements inside rates can be null");
            }
        });

        if(!rates.stream()
                .filter(fxRate -> fxRate.getCurrencyContext() == CurrencyContext.REQUEST)
                .map(fxRate -> fxRate.getRate().compareTo(BigDecimal.ONE) == 0)
                .findFirst()
                .orElseThrow()
        ) {
            throw new IllegalArgumentException("Fx rate for REQUEST must be equal to 1");
        }

        return new FxInfo(lockId, new HashSet<>(rates));
    }

    public FxRate getFxRate(CurrencyContext context) {
        return rates.stream()
                .filter(fxRate -> fxRate.getCurrencyContext() == context)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing FX rate for context: " + context));
    }

    public BigDecimal getRate(CurrencyContext context) {
        return rates.stream()
                .filter(fxRate -> fxRate.getCurrencyContext() == context)
                .map(fxRate -> fxRate.getRate())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing FX rate for context: " + context));
    }

    public BigDecimal convert(BigDecimal amount, CurrencyContext context) {
        BigDecimal converted = amount.multiply(getRate(context)).setScale(2, RoundingMode.HALF_EVEN);

        if(converted.signum() == 0) {
            throw new AmountTooSmallException(getFxRate(context).getCurrency());
        }

        return converted;
    }
}
