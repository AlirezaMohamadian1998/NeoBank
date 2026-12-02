package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record TransferDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        CounterpartyResponse counterparty
) implements TransactionDetailResponse {
}
