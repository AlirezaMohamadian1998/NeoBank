package com.neobank.neobank.transaction.detail.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Credit card interest or a Late Fee.")
public record CreditCardChargeDetail(
        @JsonUnwrapped
        TransactionSummary summary,

        @Schema(description = "The statement that charged it.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
        String statementReference
) implements TransactionDetailResponse {
}
