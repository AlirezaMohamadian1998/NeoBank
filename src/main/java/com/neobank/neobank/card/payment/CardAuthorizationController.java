package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.payment.dto.CardAuthorizationListItem;
import com.neobank.neobank.card.payment.dto.CardCaptureRequest;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.payment.dto.MerchantCardAuthorizationResponse;
import com.neobank.neobank.transaction.EntryDirection;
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

    @PostMapping("/api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture")
    public ResponseEntity<CardCaptureResponse> captureCardAuthorization(
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String merchantAccountNumber,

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

    @GetMapping("/api/card-authorizations")
    public PagedModel<CardAuthorizationListItem> getCardAuthorizations(
            @RequestParam(required = false)
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            @RequestParam(required = false) EntryDirection direction,
            @RequestParam(required = false) CardAuthorizationStatus status,
            Principal principal,
            Pageable pageable
    ) {
        return new PagedModel<>(cardAuthorizationService.getAuthorizations(accountNumber, direction, status, principal.getName(), pageable));
    }

    @PostMapping("/api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/release")
    public MerchantCardAuthorizationResponse releaseCardAuthorization(
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String merchantAccountNumber,

            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Authorization reference must be 32 hexadecimal characters")
            String authorizationReference,

            Principal principal
    ) {
        return cardAuthorizationService.releaseForMerchant(merchantAccountNumber, authorizationReference, principal.getName());
    }
}
