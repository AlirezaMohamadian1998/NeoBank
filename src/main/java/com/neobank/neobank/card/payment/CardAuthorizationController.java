package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.payment.dto.CardCaptureRequest;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.payment.dto.MerchantCardAuthorizationResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class CardAuthorizationController {

    private final CardAuthorizationService cardAuthorizationService;

    @PostMapping("/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture")
    public ResponseEntity<CardCaptureResponse> captureCardAuthorization(
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String merchantAccountNumber,

            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Authorization reference must be 32 hexadecimal characters")
            String authorizationReference,

            @RequestBody @Valid CardCaptureRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(cardAuthorizationService.captureForMerchant(
                        merchantAccountNumber,
                        authorizationReference,
                        request.amount(),
                        idempotencyKey,
                        jwt.getSubject()
                ));
    }

    @PostMapping("/{merchantAccountNumber}/card-authorizations/{authorizationReference}/release")
    public MerchantCardAuthorizationResponse releaseCardAuthorization(
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String merchantAccountNumber,

            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Authorization reference must be 32 hexadecimal characters")
            String authorizationReference,

            @AuthenticationPrincipal Jwt jwt
    ) {
        return cardAuthorizationService.releaseForMerchant(merchantAccountNumber, authorizationReference, jwt.getSubject());
    }
}
