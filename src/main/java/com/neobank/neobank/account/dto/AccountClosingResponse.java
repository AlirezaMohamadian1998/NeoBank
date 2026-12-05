package com.neobank.neobank.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

public record AccountClosingResponse(
        String accountNumber,
        Instant closedAt,
        String payoutAccountNumber,
        // left out when the account was empty
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AccountClosingPayoutResponse payout
) {
}
