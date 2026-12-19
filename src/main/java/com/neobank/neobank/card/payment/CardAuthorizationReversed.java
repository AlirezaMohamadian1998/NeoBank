package com.neobank.neobank.card.payment;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;

// A held Card Authorization reverted before Capture, carrying everything the inbox notification needs
public record CardAuthorizationReversed(
        String authorizationReference,
        Long customerId,
        BigDecimal heldAmount,
        CurrencyCode heldCurrency,
        String merchantName,
        String cardLastFour,
        CardAuthorizationReversalReason reason
) {
    public static final String TYPE = "CardAuthorizationReversed";

    public static final int VERSION = 1;
}
