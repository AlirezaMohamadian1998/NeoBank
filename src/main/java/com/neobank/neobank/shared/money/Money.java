package com.neobank.neobank.shared.money;

import lombok.experimental.UtilityClass;

import java.math.BigDecimal;

@UtilityClass
public class Money {

    // Strips trailing zeros first, so 10.500 still counts as 10.50
    public static boolean hasFractionalCents(BigDecimal amount) {
        return amount.stripTrailingZeros().scale() > 2;
    }
}
