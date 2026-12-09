package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.payment.dto.CardRefundResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Tag(name = "Card Payments")
@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class CardRefundController {

    private final CardRefundService cardRefundService;

    @Operation(
            summary = "Refund a Purchase",
            description = "For a merchant at the bank: refunds the whole of a captured Purchase made to its Deposit Account. "
                    + "The Purchase's amount, converted at the current rate if needed, goes from the merchant's account back "
                    + "to the card's funding account, or to the Payout Account if that account has closed. A Purchase is "
                    + "refunded once."
    )
    @ApiResponse(responseCode = "201", description = "Refunded.")
    @ApiResponse(responseCode = "400", description = "Invalid account number, Purchase reference or `Idempotency-Key`.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with the merchant's number, or that account received no Purchase with this reference.")
    @ApiResponse(responseCode = "409", description = "The Purchase was already refunded or isn't complete, the merchant's account is "
            + "frozen, closed or lacks the Available balance, or the `Idempotency-Key` was used with a different body.")
    @ApiResponse(responseCode = "503", description = "The exchange rate provider is unavailable for a refund in another currency, "
            + "or another request on the same data is in progress; only the latter sends `Retry-After`.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying; sent only when another request on the same data is in progress.", schema = @Schema(type = "integer")))
    @PostMapping("/{merchantAccountNumber}/card-refunds/{purchaseReference}")
    public ResponseEntity<CardRefundResponse> refundCardPurchase(
            @Parameter(description = "The 14-digit number of the merchant's Deposit Account, which the customer owns.", example = "40281937465099")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String merchantAccountNumber,

            @Parameter(description = "The Purchase's 32-character reference: its transaction reference.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Purchase reference must be 32 hexadecimal characters")
            String purchaseReference,

            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(cardRefundService.refundPurchase(
                        merchantAccountNumber,
                        purchaseReference,
                        idempotencyKey,
                        principal.getName()
                ));
    }
}
