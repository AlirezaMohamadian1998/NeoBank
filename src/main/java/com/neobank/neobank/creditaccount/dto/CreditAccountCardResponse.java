package com.neobank.neobank.creditaccount.dto;

import com.neobank.neobank.card.CardStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A credit card linked to a Credit Account.")
public record CreditAccountCardResponse(
        @Schema(description = "The card's reference, to manage it with.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
        String cardReference,

        @Schema(description = "The last four digits of the card number.", example = "7731")
        String lastFourDigits,

        @Schema(description = "Where the card is in its life.")
        CardStatus status
) {
}
