package com.neobank.neobank.card.debit;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.debit.dto.DebitCardIssueResponse;
import com.neobank.neobank.card.debit.dto.DebitCardRetrieveResponse;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
import java.util.Set;

@Tag(name = "Debit Cards")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class DebitCardController {

    private final DebitCardService debitCardService;

    @Operation(
            summary = "Issue a debit card",
            description = "Issues a debit card on one of the customer's Current Accounts, which funds its Purchases. "
                    + "The card starts `INACTIVE`; activate it with `PATCH .../status/ACTIVE`. It gets the default "
                    + "spending limits for the account's currency. A Savings Account can't fund a card."
    )
    @ApiResponse(responseCode = "201", description = "The card is issued.")
    @ApiResponse(responseCode = "400", description = "Invalid account number or `Idempotency-Key`, or the account is a Savings Account.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with this number.")
    @ApiResponse(responseCode = "409", description = "The account is frozen or closed, or the `Idempotency-Key` was used for another account.")
    @PostMapping("/accounts/{accountNumber}/debit-cards")
    public ResponseEntity<DebitCardIssueResponse> issueDebitCard(
            Principal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Parameter(description = "The 14-digit number of the Current Account that funds the card.", example = "40281937465012")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(debitCardService.issueDebitCard(principal.getName(), accountNumber, idempotencyKey));
    }

    @Operation(summary = "Get a debit card", description = "One of the customer's debit cards, with its spending limits and what it spent today (UTC).")
    @ApiResponse(responseCode = "200", description = "The card.")
    @ApiResponse(responseCode = "400", description = "The card reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no debit card with this reference.")
    @GetMapping("/debit-cards/{cardReference}")
    public ResponseEntity<DebitCardRetrieveResponse> getDebitCard(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            Principal principal
    ) {
        return ResponseEntity.ok(
                debitCardService.getDebitCard(cardReference, principal.getName())
        );
    }

    @Operation(summary = "List the customer's debit cards", description = "A page of the customer's debit cards, of every status or only the given ones.")
    @ApiResponse(responseCode = "200", description = "A page of cards.")
    @GetMapping("/debit-cards")
    public ResponseEntity<PagedModel<DebitCardRetrieveResponse>> getDebitCards(
            Principal principal,
            @Parameter(description = "Only cards in these statuses; repeat it for several, as in `?status=FROZEN&status=INACTIVE`. Left out, cards of every status are listed.")
            @RequestParam(required = false) Set<CardStatus> status,
            Pageable pageable
    ) {

        Page<DebitCardRetrieveResponse> page = debitCardService.getDebitCards(principal.getName(), status, pageable);

        return ResponseEntity.ok(new PagedModel<>(page));
    }

    @Operation(
            summary = "Change a debit card's status",
            description = """
                    Moves the card to `status`:
                    - `ACTIVE`: activates an `INACTIVE` card, or unfreezes a `FROZEN` one.
                    - `FROZEN`: Freezes an `ACTIVE` card until it is set `ACTIVE` again.
                    - `BLOCKED`: Blocks a lost or stolen card for good, from `INACTIVE`, `ACTIVE` or `FROZEN`. It can only be closed afterwards.
                    - `CLOSED`: closes the card for good, from any other status.
                    - `INACTIVE`: not allowed.

                    An expired card can only be closed.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The card with its new status.")
    @ApiResponse(responseCode = "400", description = "The card reference isn't 32 hexadecimal characters, or `status` is `INACTIVE` or unknown.")
    @ApiResponse(responseCode = "404", description = "The customer has no debit card with this reference.")
    @ApiResponse(responseCode = "409", description = "The card can't move from its current status to `status`, or it has expired.")
    @PatchMapping("/debit-cards/{cardReference}/status/{status}")
    public ResponseEntity<DebitCardRetrieveResponse> changeCardStatus(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,

            @Parameter(description = "The status to move the card to.") @PathVariable CardStatus status,
            Principal principal

    ) {
        return ResponseEntity.ok(debitCardService.changeCardStatus(cardReference, principal.getName(), status));
    }

    @Operation(
            summary = "Change a debit card's spending limits",
            description = "Sets the most one Purchase may be, and the most the card may spend per day (UTC), in the "
                    + "funding account's currency. The per-transaction limit can't exceed the daily limit, and neither can "
                    + "exceed the bank's maximum for the currency."
    )
    @ApiResponse(responseCode = "200", description = "The card with its new limits.")
    @ApiResponse(responseCode = "400", description = "Invalid body, a limit is over the bank's maximum, or the per-transaction limit is over the daily limit.")
    @ApiResponse(responseCode = "404", description = "The customer has no debit card with this reference.")
    @ApiResponse(responseCode = "409", description = "The card is blocked or closed.")
    @PutMapping("/debit-cards/{cardReference}/spending-limits")
    public ResponseEntity<DebitCardRetrieveResponse> updateSpendingLimits(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @RequestBody @Valid CardSpendingLimitsUpdateRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(debitCardService.updateSpendingLimits(cardReference, principal.getName(), request));
    }
}
