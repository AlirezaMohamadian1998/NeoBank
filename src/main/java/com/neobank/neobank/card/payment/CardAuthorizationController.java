package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.payment.dto.CardAuthorizationListItem;
import com.neobank.neobank.card.payment.dto.CardCaptureRequest;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.payment.dto.MerchantCardAuthorizationResponse;
import com.neobank.neobank.transaction.EntryDirection;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Tag(name = "Card Payments")
@RestController
@RequiredArgsConstructor
public class CardAuthorizationController {

    private final CardAuthorizationService cardAuthorizationService;

    @Operation(
            summary = "Capture an Authorization",
            description = "For a merchant at the bank: claims up to the authorized amount of an `AUTHORIZED` Authorization "
                    + "on its Deposit Account, which turns it into a Purchase. Capturing less than authorized releases the "
                    + "rest of the Hold. `amount` is in the Authorization's currency."
    )
    @ApiResponse(responseCode = "201", description = "Captured.")
    @ApiResponse(responseCode = "400", description = "Invalid body, path or `Idempotency-Key`, or the amount is over the authorized amount.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with the merchant's number, or that account has no Authorization with this reference.")
    @ApiResponse(responseCode = "409", description = "The Authorization is no longer `AUTHORIZED` or has expired, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture")
    public ResponseEntity<CardCaptureResponse> captureCardAuthorization(
            @Parameter(description = "The 14-digit number of the merchant's Deposit Account, which the customer owns.", example = "40281937465099")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String merchantAccountNumber,

            @Parameter(description = "The Authorization's 32-character reference.", example = "2b4d6f8a0c1e3a5b7d9f1a3c5e7b9d0f")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Authorization reference must be 32 hexadecimal characters")
            String authorizationReference,

            @RequestBody @Valid CardCaptureRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(cardAuthorizationService.captureForMerchant(
                        merchantAccountNumber,
                        authorizationReference,
                        request.amount(),
                        idempotencyKey,
                        principal.getName()
                ));
    }

    @Operation(
            summary = "List Authorizations",
            description = "A page of the Authorizations that touch the customer, newest first; a requested sort is ignored. "
                    + "`direction=DEBIT` lists those made with the customer's cards, `direction=CREDIT` those to the "
                    + "customer's Deposit Accounts as a merchant; without it, both. A payment with the customer's own card "
                    + "into their own account is a single `DEBIT` item without a filter, and a `CREDIT` item with `direction=CREDIT`."
    )
    @ApiResponse(responseCode = "200", description = "A page of Authorizations; each item's `direction` tells which side it is.")
    @ApiResponse(responseCode = "404", description = "The customer has no Deposit Account or credit account with `accountNumber`.")
    @GetMapping("/api/card-authorizations")
    public PagedModel<CardAuthorizationListItem> getCardAuthorizations(
            @Parameter(description = "Only Authorizations on this Deposit Account or credit account, or its cards.", example = "40281937465012")
            @RequestParam(required = false)
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            @Parameter(description = "`DEBIT`: made with the customer's cards. `CREDIT`: to the customer as a merchant.")
            @RequestParam(required = false) EntryDirection direction,

            @Parameter(description = "Only Authorizations with this status.") @RequestParam(required = false)
            CardAuthorizationStatus status,

            @Parameter(description = "`true`: only those whose Purchase was refunded. `false`: all others, including those not captured yet. Without it, both.")
            @RequestParam(required = false)
            Boolean purchaseRefunded,

            Principal principal,
            Pageable pageable
    ) {
        return new PagedModel<>(cardAuthorizationService.getAuthorizations(accountNumber, direction, status, purchaseRefunded, principal.getName(), pageable));
    }

    @Operation(
            summary = "Get an Authorization",
            description = "One Authorization that touches the signed-in customer, as the cardholder (`DEBIT`) or as the "
                    + "receiving merchant (`CREDIT`). A payment with the customer's own card into their own account is "
                    + "returned from the cardholder's side (`DEBIT`)."
    )
    @ApiResponse(responseCode = "200", description = "The Authorization; `direction` tells which side it is.")
    @ApiResponse(responseCode = "400", description = "The Authorization reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No Authorization with this reference belongs to the customer.")
    @GetMapping("/api/card-authorizations/{authorizationReference}")
    public CardAuthorizationListItem getCardAuthorization(
            @Parameter(description = "The Authorization's 32-character reference.", example = "2b4d6f8a0c1e3a5b7d9f1a3c5e7b9d0f")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Authorization reference must be 32 hexadecimal characters")
            String authorizationReference,
            Principal principal
    ) {
        return cardAuthorizationService.getAuthorization(authorizationReference, principal.getName());
    }

    @Operation(
            summary = "Release an Authorization",
            description = "For a merchant at the bank: drops an `AUTHORIZED` Authorization on its Deposit Account without "
                    + "capturing it, which removes its Hold. Releasing an already released one changes nothing."
    )
    @ApiResponse(responseCode = "200", description = "Released.")
    @ApiResponse(responseCode = "400", description = "Invalid account number or Authorization reference.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with the merchant's number, or that account has no Authorization with this reference.")
    @ApiResponse(responseCode = "409", description = "The Authorization was captured or has expired.")
    @PostMapping("/api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/release")
    public MerchantCardAuthorizationResponse releaseCardAuthorization(
            @Parameter(description = "The 14-digit number of the merchant's Deposit Account, which the customer owns.", example = "40281937465099")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String merchantAccountNumber,

            @Parameter(description = "The Authorization's 32-character reference.", example = "2b4d6f8a0c1e3a5b7d9f1a3c5e7b9d0f")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Authorization reference must be 32 hexadecimal characters")
            String authorizationReference,

            Principal principal
    ) {
        return cardAuthorizationService.releaseForMerchant(merchantAccountNumber, authorizationReference, principal.getName());
    }
}
