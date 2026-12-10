package com.neobank.neobank.card.credit.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "The terms a new credit card is issued on.")
public record CreditCardTermsResponse(
        @Schema(description = "The share of a statement's closing balance that its minimum payment is, as a fraction: 0.03 is 3%.", example = "0.03")
        BigDecimal minimumPaymentPercent,
        @Schema(description = "How many days after its statement date a statement's minimum payment is due.", example = "25")
        int paymentDueDays,
        @Schema(description = "The terms for each currency a card can be issued in.")
        List<CreditCardCurrencyTermsResponse> currencies
) {
}
