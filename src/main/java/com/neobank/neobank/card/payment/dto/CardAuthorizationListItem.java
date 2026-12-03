package com.neobank.neobank.card.payment.dto;

public sealed interface CardAuthorizationListItem permits CardAuthorizationResponse, MerchantCardAuthorizationResponse {
}
