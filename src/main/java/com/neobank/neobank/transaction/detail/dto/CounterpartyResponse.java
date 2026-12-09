package com.neobank.neobank.transaction.detail.dto;

import io.swagger.v3.oas.annotations.media.Schema;


@Schema(description = "The other party of a transfer.")
public record CounterpartyResponse(
        @Schema(description = "The 14-digit number of their account.", example = "40281937465077")
        String accountNumber,

        @Schema(description = "Their full name.", example = "Ada Lovelace")
        String fullName
) {
}
