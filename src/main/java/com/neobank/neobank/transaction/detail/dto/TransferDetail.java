package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A transfer or account closing payout.")
public record TransferDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "The recipient for the sender, the sender for the recipient.")
        CounterpartyResponse counterparty
) implements TransactionDetailResponse {
}
