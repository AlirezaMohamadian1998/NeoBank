package com.neobank.neobank.card;

import com.neobank.neobank.card.dto.CardTransactionFilter;
import com.neobank.neobank.card.payment.CardPaymentService;
import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Tag(name = "Card Payments")
@RestController
@RequestMapping("/api/cards")
@RequiredArgsConstructor
public class CardController {

    private final CardPaymentService cardPaymentService;

    private final CardTransactionService cardTransactionService;

    @Operation(
            summary = "Pay with a card",
            description = """
                    Makes a Purchase with one of the customer's debit or credit cards. The card must be `ACTIVE` and not
                    expired, the amount must fit its spending limits, and its funding account must have the Available
                    balance or Available credit.

                    - **Merchant at the bank** (`merchantAccountNumber` set): an Authorization puts a Hold on the funding
                      account. The merchant captures or releases it; after ${card-authorizations.hold-duration} without
                      either, it expires and the Hold goes.
                    - **Outside merchant** (`merchantAccountNumber` left out): the payment is captured at once.

                    A payment in another currency is converted at the current rate, with no FX rate lock.
                    """
    )
    @ApiResponse(responseCode = "201", description = "Authorized; for an outside merchant, already `CAPTURED`.")
    @ApiResponse(responseCode = "400", description = "Invalid body, card reference or `Idempotency-Key`, or the merchant's account is the card's funding account.")
    @ApiResponse(responseCode = "404", description = "The customer has no card with this reference, or no Deposit Account has the merchant's number.")
    @ApiResponse(responseCode = "409", description = "The card is expired or not `ACTIVE`, a spending limit would be exceeded, the funding "
            + "account is frozen or closed or lacks the Available balance or Available credit, the merchant's account is "
            + "closed, or the `Idempotency-Key` was used with a different body.")
    @ApiResponse(responseCode = "503", description = "The exchange rate provider is unavailable for a payment in another currency, "
            + "or another request on the same data is in progress; only the latter sends `Retry-After`.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying; sent only when another request on the same data is in progress.", schema = @Schema(type = "integer")))
    @PostMapping("/{cardReference}/payments")
    public ResponseEntity<CardAuthorizationResponse> authorizePayment(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            @PathVariable
            String cardReference,

            @RequestBody @Valid CardPurchaseRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(cardPaymentService.authorizePayment(cardReference, request, idempotencyKey, principal.getName()));
    }

    @Operation(
            summary = "List a card's transactions",
            description = "A page of the transactions made with one of the customer's debit or credit cards, newest "
                    + "first, optionally between two times."
    )
    @ApiResponse(responseCode = "200", description = "A page of transactions.")
    @ApiResponse(responseCode = "400", description = "Invalid card reference or filter: a time in the future, or `dateFrom` after `dateTo`.")
    @ApiResponse(responseCode = "404", description = "The customer has no card with this reference.")
    @GetMapping("/{cardReference}/transactions")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getTransactions(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            @PathVariable
            String cardReference,

            @Valid @ModelAttribute CardTransactionFilter filter,
            Principal principal,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                cardTransactionService.getTransactions(cardReference, filter, principal.getName(), pageable)));
    }
}
