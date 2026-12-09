package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A transaction with the common fields only.")
public record TransactionDetail(
        @JsonUnwrapped
        TransactionSummary summary
) implements TransactionDetailResponse {
}
