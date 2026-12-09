package com.neobank.neobank.card.debit;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.debit.dto.DebitCardIssueResponse;
import com.neobank.neobank.card.debit.dto.DebitCardRetrieveResponse;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Tag(name = "Debit Cards")
@RestController
@RequestMapping("/api/debit-cards")
@RequiredArgsConstructor
public class DebitCardController {

    private final DebitCardService debitCardService;

    @PostMapping("/{accountNumber}")
    public ResponseEntity<DebitCardIssueResponse> issueDebitCard(
            Principal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(debitCardService.issueDebitCard(principal.getName(), accountNumber, idempotencyKey));
    }

    @GetMapping("/{cardReference}")
    public ResponseEntity<DebitCardRetrieveResponse> getDebitCard(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            Principal principal
    ) {
        return ResponseEntity.ok(
                debitCardService.getDebitCard(cardReference, principal.getName())
        );
    }

    @GetMapping
    public ResponseEntity<PagedModel<DebitCardRetrieveResponse>> getDebitCards(
            Principal principal,
            Pageable pageable
    ) {

        Page<DebitCardRetrieveResponse> page = debitCardService.getDebitCards(principal.getName(), pageable);

        return ResponseEntity.ok(new PagedModel<>(page));
    }

    @PatchMapping("/{cardReference}/status/{status}")
    public ResponseEntity<DebitCardRetrieveResponse> changeCardStatus(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,

            @PathVariable CardStatus status,
            Principal principal

    ) {
        return ResponseEntity.ok(debitCardService.changeCardStatus(cardReference, principal.getName(), status));
    }

    @PutMapping("/{cardReference}/spending-limits")
    public ResponseEntity<DebitCardRetrieveResponse> updateSpendingLimits(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @RequestBody @Valid CardSpendingLimitsUpdateRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(debitCardService.updateSpendingLimits(cardReference, principal.getName(), request));
    }
}
