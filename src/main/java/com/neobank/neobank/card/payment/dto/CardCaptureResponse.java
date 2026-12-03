package com.neobank.neobank.card.payment.dto;

import com.neobank.neobank.shared.money.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;

public record CardCaptureResponse(
        String authorizationReference,
        String purchaseReference,
        BigDecimal authorizedAmount,
        BigDecimal capturedAmount,
        CurrencyCode currency,
        BigDecimal creditedAmount,
        CurrencyCode creditedCurrency,
        BigDecimal balanceAfter,
        String merchantName,
        String merchantAccountNumber,
        String cardLastFourDigits,
        Instant createdAt
) {}
