package com.neobank.neobank.shared.money;

import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.util.Map;
import java.util.stream.Collectors;

// YAML reads 15000.00 as the double 15000.0, so amounts from config lose their cents.
@UtilityClass
public class ConfiguredAmounts {

    // More than two decimals are kept, for the properties' validation to reject.
    public static BigDecimal withCents(BigDecimal amount) {
        return amount == null || amount.scale() >= 2 ? amount : amount.setScale(2);
    }

    public static <K> Map<K, BigDecimal> allWithCents(Map<K, BigDecimal> amounts) {
        return amounts == null ? null : amounts.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> withCents(entry.getValue())));
    }
}
