package com.neobank.neobank.card.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(
        description = "An Authorization, from the side of the customer: `DEBIT` items are made with their cards, "
                + "`CREDIT` items are to their Deposit Accounts as a merchant. Each item's `direction` tells which.",
        oneOf = {CardAuthorizationResponse.class, MerchantCardAuthorizationResponse.class}
)
public sealed interface CardAuthorizationListItem permits CardAuthorizationResponse, MerchantCardAuthorizationResponse {
}
