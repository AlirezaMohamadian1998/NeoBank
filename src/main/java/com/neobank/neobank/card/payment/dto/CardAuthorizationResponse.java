package com.neobank.neobank.card.payment.dto;

import com.neobank.neobank.card.payment.CardAuthorizationStatus;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;

import java.math.BigDecimal;
import java.time.Instant;

public record CardAuthorizationResponse(
        String authorizationReference,
        CardAuthorizationStatus status,
        EntryDirection direction,
        BigDecimal amount,
        CurrencyCode currency,
        BigDecimal heldAmount,
        CurrencyCode heldCurrency,
        String merchantName,
        String cardLastFourDigits,
        String cardReference,
        String linkedAccountNumber,
        Instant authorizedAt,
        Instant expiresAt,
        BigDecimal capturedAmount,
        String purchaseReference
) implements CardAuthorizationListItem {}
