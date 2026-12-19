package com.neobank.neobank.card.payment;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;

// A Card Authorization placed on a cardholder's account, carrying everything the inbox notification needs
public record CardAuthorized(
        String authorizationReference,
        Long customerId,
        BigDecimal heldAmount,
        CurrencyCode heldCurrency,
        String merchantName,
        String cardLastFour
) {
    public static final String TYPE = "CardAuthorized";

    public static final int VERSION = 1;
}
