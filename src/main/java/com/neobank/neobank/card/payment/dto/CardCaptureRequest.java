package com.neobank.neobank.card.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

@Schema(description = "Captures an Authorization.")
public record CardCaptureRequest(
        @Schema(description = "The amount to claim, in the Authorization's currency, at most the authorized amount; the rest of the Hold is released.", example = "45.00")
        @Positive(message = "Amount must be a positive number")
        @NotNull(message = "Amount cannot be null")
        @Digits(integer = 17, fraction = 2, message = "Amount must be a valid decimal number")
        BigDecimal amount
) {}
