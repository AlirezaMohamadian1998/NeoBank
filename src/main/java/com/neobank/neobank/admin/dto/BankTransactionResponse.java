package com.neobank.neobank.admin.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.neobank.neobank.transaction.detail.dto.FxRatesResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "A transaction with every leg, the bank's own included.")
public record BankTransactionResponse(
        @JsonUnwrapped
        BankTransactionSummaryResponse summary,

        @Schema(description = "The note the customer added; null if none.", example = "Rent for December")
        String note,

        @Schema(description = "The exchange rates used; null when it stayed in one currency.")
        FxRatesResponse fx,

        @Schema(description = "Every leg, in the order they were posted.")
        List<LedgerEntryResponse> entries
) {
}
