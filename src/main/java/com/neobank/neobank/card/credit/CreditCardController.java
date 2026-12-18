package com.neobank.neobank.card.credit;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTermsResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTransactionFilter;
import com.neobank.neobank.card.credit.dto.CreditLimitReductionRequest;
import com.neobank.neobank.card.credit.dto.CreditStatementResponse;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
import java.util.Set;

@Tag(name = "Credit Cards")
@RestController
@RequestMapping("/api/credit-cards")
@RequiredArgsConstructor
public class CreditCardController {

    private final CreditCardService creditCardService;

    @Operation(
            summary = "Show the terms of a new credit card",
            description = "The interest rate and fees a card applied for now gets in each currency, and the bank's usual credit "
                    + "limit, which the Admin approving the card may change. Each statement's "
                    + "minimum payment is `minimumPaymentPercent` of its closing balance, at least the currency's "
                    + "`minimumPaymentFloor` and at most the closing balance, and is due `paymentDueDays` days after the "
                    + "statement date. Missing it charges the currency's `lateFee`."
    )
    @ApiResponse(responseCode = "200", description = "The terms.")
    @GetMapping("/terms")
    public ResponseEntity<CreditCardTermsResponse> getCreditCardTerms() {
        return ResponseEntity.ok(creditCardService.getTerms());
    }

    @Operation(summary = "Get a credit card", description = "One of the customer's credit cards, with its credit account's balance, Available credit, interest rate, next statement date and spending limits.")
    @ApiResponse(responseCode = "200", description = "The card.")
    @ApiResponse(responseCode = "400", description = "The card reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference.")
    @GetMapping("/{cardReference}")
    public ResponseEntity<CreditCardRetrieveResponse> getCreditCard(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.getCreditCard(cardReference, principal.getName()));
    }

    @Operation(summary = "List the customer's credit cards", description = "A page of the customer's credit cards, of every status or only the given ones.")
    @ApiResponse(responseCode = "200", description = "A page of cards.")
    @GetMapping
    public ResponseEntity<PagedModel<CreditCardRetrieveResponse>> getCreditCards(
            Principal principal,
            @Parameter(description = "Only cards in these statuses; repeat it for several, as in `?status=FROZEN&status=INACTIVE`. Left out, cards of every status are listed.")
            @RequestParam(required = false) Set<CardStatus> status,
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(creditCardService.getCreditCards(principal.getName(), status, pageable)));
    }

    @Operation(
            summary = "Change a credit card's status",
            description = """
                    Moves the card to `status`:
                    - `ACTIVE`: activates an `INACTIVE` card, or unfreezes a `FROZEN` one.
                    - `FROZEN`: Freezes an `ACTIVE` card until it is set `ACTIVE` again.
                    - `BLOCKED`: Blocks a lost or stolen card for good, from `INACTIVE`, `ACTIVE` or `FROZEN`. It can only be closed afterwards.
                    - `CLOSED`: closes the card for good, from any other status. The Credit Account and what is owed stay; use `POST /api/credit-accounts/{accountNumber}/close` to pay off and close both.
                    - `INACTIVE`: not allowed.

                    An expired card can only be closed.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The card with its new status.")
    @ApiResponse(responseCode = "400", description = "The card reference isn't 32 hexadecimal characters, or `status` is `INACTIVE` or unknown.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference.")
    @ApiResponse(responseCode = "409", description = "The card can't move from its current status to `status`, or it has expired.")
    @PatchMapping("/{cardReference}/status/{status}")
    public ResponseEntity<CreditCardRetrieveResponse> changeCardStatus(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @Parameter(description = "The status to move the card to.") @PathVariable CardStatus status,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.changeCardStatus(cardReference, principal.getName(), status));
    }

    @Operation(
            summary = "Replace a blocked or closed credit card",
            description = """
                    Issues a new card for a `BLOCKED` or `CLOSED` one, on the same credit account: a new reference, last
                    four digits and expiry month, with the old card's spending limits. The new card starts `INACTIVE`, for
                    the customer to activate. The old card keeps its status.

                    Use it for a lost or stolen card (block it first), a card closed by mistake, or an expired card (close
                    it first). It's refused while the credit account has another card that isn't `BLOCKED` or `CLOSED`, so
                    one card is replaced once.

                    What is owed, the statements and the transactions belong to the credit account, so both cards show
                    the same ones. No Application is needed, as the credit limit stays the same.
                    """
    )
    @ApiResponse(responseCode = "201", description = "The new card.")
    @ApiResponse(responseCode = "400", description = "The card reference isn't 32 hexadecimal characters, or the `Idempotency-Key` is invalid.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference.")
    @ApiResponse(responseCode = "409", description = "The card is neither `BLOCKED` nor `CLOSED`, the credit account is closed or already has a card "
            + "that isn't `BLOCKED` or `CLOSED` (the card was already replaced), or the `Idempotency-Key` was used with another card.")
    @PostMapping("/{cardReference}/replacement")
    public ResponseEntity<CreditCardRetrieveResponse> replaceCreditCard(
            @Parameter(description = "The old card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditCardService.replaceCreditCard(cardReference, principal.getName(), idempotencyKey));
    }

    @Operation(
            summary = "Change a credit card's spending limits",
            description = "Sets the most one Purchase may be, and the most the card may spend per day (UTC), in the card's "
                    + "currency. The per-transaction limit can't exceed the daily limit, and neither can exceed the bank's "
                    + "maximum for the currency. Purchases are also limited by the Available credit."
    )
    @ApiResponse(responseCode = "200", description = "The card with its new limits.")
    @ApiResponse(responseCode = "400", description = "Invalid body, a limit is over the bank's maximum, or the per-transaction limit is over the daily limit.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference.")
    @ApiResponse(responseCode = "409", description = "The card is blocked or closed.")
    @PutMapping("/{cardReference}/spending-limits")
    public ResponseEntity<CreditCardRetrieveResponse> updateSpendingLimits(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @RequestBody @Valid CardSpendingLimitsUpdateRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.updateSpendingLimits(cardReference, principal.getName(), request));
    }

    @Operation(
            summary = "Lower a credit card's Credit Limit",
            description = """
                    Lowers the Credit Limit of the card's credit account at once; no Application is needed. The new limit must be
                    below the current one and at least what is owed plus what is on hold, so the Available credit never drops
                    below zero. A pending Credit Limit Increase stays pending. To raise the limit, apply for a Credit Limit
                    Increase instead.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The card with its credit account's new limit.")
    @ApiResponse(responseCode = "400", description = "Invalid body or card reference, or the new limit isn't below the current one.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference.")
    @ApiResponse(responseCode = "409", description = "The new limit is below what is owed plus what is on hold, or the credit account is closed.")
    @PutMapping("/{cardReference}/credit-limit")
    public ResponseEntity<CreditCardRetrieveResponse> lowerCreditLimit(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,

            @RequestBody
            @Valid
            CreditLimitReductionRequest request,

            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.lowerCreditLimit(cardReference, principal.getName(), request.creditLimit()));
    }

    @Operation(
            summary = "List a credit card's transactions",
            description = "A page of the transactions on the card's credit account, newest first, optionally filtered by type and time."
    )
    @ApiResponse(responseCode = "200", description = "A page of transactions.")
    @ApiResponse(responseCode = "400", description = "Invalid card reference or filter: a date in the future, or `dateFrom` after `dateTo`.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference.")
    @GetMapping("/{cardReference}/transactions")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getTransactions(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @Valid @ModelAttribute CreditCardTransactionFilter filter,
            Principal principal,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                creditCardService.getTransactions(cardReference, filter, principal.getName(), pageable)));
    }

    @Operation(
            summary = "List a credit card's statements",
            description = "A page of the card's monthly statements. No interest is charged while each statement is paid in "
                    + "full by its due date; otherwise a statement charges interest on its average daily balance at the "
                    + "annual rate. A statement whose minimum payment is missed gets a Late Fee."
    )
    @ApiResponse(responseCode = "200", description = "A page of statements.")
    @ApiResponse(responseCode = "400", description = "The card reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference.")
    @GetMapping("/{cardReference}/statements")
    public ResponseEntity<PagedModel<CreditStatementResponse>> getStatements(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            Principal principal,
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(creditCardService.getStatements(cardReference, principal.getName(), pageable)));
    }

    @Operation(summary = "Get a credit card statement", description = "One of the card's monthly statements.")
    @ApiResponse(responseCode = "200", description = "The statement.")
    @ApiResponse(responseCode = "400", description = "A reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference, or the card has no statement with this reference.")
    @GetMapping("/{cardReference}/statements/{statementReference}")
    public ResponseEntity<CreditStatementResponse> getStatement(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @Parameter(description = "The statement's 32-character reference.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Statement reference must be 32 hexadecimal characters")
            String statementReference,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.getStatement(cardReference, statementReference, principal.getName()));
    }

    @Operation(summary = "List a statement's lines", description = "A page of the transactions in one statement's period, oldest first.")
    @ApiResponse(responseCode = "200", description = "A page of transactions.")
    @ApiResponse(responseCode = "400", description = "A reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no credit card with this reference, or the card has no statement with this reference.")
    @GetMapping("/{cardReference}/statements/{statementReference}/lines")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getStatementLines(
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @Parameter(description = "The statement's 32-character reference.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Statement reference must be 32 hexadecimal characters")
            String statementReference,
            Principal principal,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                creditCardService.getStatementLines(cardReference, statementReference, principal.getName(), pageable)));
    }
}
