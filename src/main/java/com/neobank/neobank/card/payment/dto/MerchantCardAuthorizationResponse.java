package com.neobank.neobank.card.payment.dto;

import com.neobank.neobank.card.payment.CardAuthorizationStatus;
import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;

public record MerchantCardAuthorizationResponse(
        String authorizationReference,
        CardAuthorizationStatus status,
        BigDecimal amount,
        CurrencyCode currency,
        String merchantName,
        String cardLastFourDigits,
        Instant authorizedAt,
        Instant expiresAt
) {}
