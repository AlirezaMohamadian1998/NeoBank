package com.neobank.neobank.card.credit;

import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.credit.dto.CreditCardClosingRequest;
import com.neobank.neobank.card.credit.dto.CreditCardClosingResponse;
import com.neobank.neobank.card.credit.dto.CreditCardIssueRequest;
import com.neobank.neobank.card.credit.dto.CreditCardIssueResponse;
import com.neobank.neobank.card.credit.dto.CreditCardPayoutRequest;
import com.neobank.neobank.card.credit.dto.CreditCardPayoutResponse;
import com.neobank.neobank.card.credit.dto.CreditCardRepaymentRequest;
import com.neobank.neobank.card.credit.dto.CreditCardRepaymentResponse;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTransactionFilter;
import com.neobank.neobank.card.credit.dto.CreditStatementResponse;
import com.neobank.neobank.card.credit.dto.PayoffQuoteResponse;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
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

@Tag(name = "Credit Cards")
@RestController
@RequestMapping("/api/credit-cards")
@RequiredArgsConstructor
public class CreditCardController {

    private final CreditCardService creditCardService;

    private final CreditCardBalanceService creditCardBalanceService;

    private final CreditCardClosingService creditCardClosingService;

    @PostMapping
    public ResponseEntity<CreditCardIssueResponse> issueCreditCard(
            Principal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid CreditCardIssueRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditCardService.issueCreditCard(principal.getName(), request, idempotencyKey));
    }

    @GetMapping("/{cardReference}")
    public ResponseEntity<CreditCardRetrieveResponse> getCreditCard(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.getCreditCard(cardReference, principal.getName()));
    }

    @GetMapping
    public ResponseEntity<PagedModel<CreditCardRetrieveResponse>> getCreditCards(
            Principal principal,
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(creditCardService.getCreditCards(principal.getName(), pageable)));
    }

    @PatchMapping("/{cardReference}/status/{status}")
    public ResponseEntity<CreditCardRetrieveResponse> changeCardStatus(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @PathVariable CardStatus status,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.changeCardStatus(cardReference, principal.getName(), status));
    }

    @PutMapping("/{cardReference}/spending-limits")
    public ResponseEntity<CreditCardRetrieveResponse> updateSpendingLimits(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @RequestBody @Valid CardSpendingLimitsUpdateRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.updateSpendingLimits(cardReference, principal.getName(), request));
    }

    @PostMapping("/{cardReference}/repayments")
    public ResponseEntity<CreditCardRepaymentResponse> repay(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid CreditCardRepaymentRequest request,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditCardBalanceService.repay(cardReference, request, idempotencyKey, principal.getName()));
    }

    @PostMapping("/{cardReference}/payouts")
    public ResponseEntity<CreditCardPayoutResponse> payOut(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid CreditCardPayoutRequest request,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditCardBalanceService.payOut(cardReference, request, idempotencyKey, principal.getName()));
    }

    @PostMapping("/{cardReference}/payoff-quotes")
    public ResponseEntity<PayoffQuoteResponse> quotePayoff(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditCardClosingService.quotePayoff(cardReference, principal.getName()));
    }

    @PostMapping("/{cardReference}/close")
    public ResponseEntity<CreditCardClosingResponse> close(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid CreditCardClosingRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardClosingService.close(cardReference, request, idempotencyKey, principal.getName()));
    }

    @GetMapping("/{cardReference}/transactions")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getTransactions(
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

    @GetMapping("/{cardReference}/statements")
    public ResponseEntity<PagedModel<CreditStatementResponse>> getStatements(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            Principal principal,
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(creditCardService.getStatements(cardReference, principal.getName(), pageable)));
    }

    @GetMapping("/{cardReference}/statements/{statementReference}")
    public ResponseEntity<CreditStatementResponse> getStatement(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Statement reference must be 32 hexadecimal characters")
            String statementReference,
            Principal principal
    ) {
        return ResponseEntity.ok(creditCardService.getStatement(cardReference, statementReference, principal.getName()));
    }

    @GetMapping("/{cardReference}/statements/{statementReference}/lines")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getStatementLines(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters")
            String cardReference,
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
