package com.neobank.neobank.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "A closed Deposit Account.")
public record AccountClosingResponse(
        @Schema(description = "The closed account's 14-digit number.", example = "40281937465012")
        String accountNumber,
        @Schema(description = "When the account was closed.", example = "2026-12-09T10:00:00Z")
        Instant closedAt,
        @Schema(description = "The Payout Account's 14-digit number.", example = "40281937465099")
        String payoutAccountNumber,
        // left out when the account was empty
        @Schema(description = "The payment of the balance into the Payout Account. Left out when the balance was zero.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AccountClosingPayoutResponse payout
) {
}
