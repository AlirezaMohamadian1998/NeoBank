package com.neobank.neobank.creditaccount;

import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountTransactionFilter;
import com.neobank.neobank.creditaccount.dto.CreditLimitReductionRequest;
import com.neobank.neobank.creditaccount.payoff.CreditAccountClosingService;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingRequest;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingResponse;
import com.neobank.neobank.creditaccount.payoff.dto.PayoffQuoteResponse;
import com.neobank.neobank.creditaccount.statement.dto.CreditStatementResponse;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Credit Accounts")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class CreditAccountController {

    private final CreditAccountService creditAccountService;

    private final CreditAccountPaymentService creditAccountPaymentService;

    private final CreditAccountClosingService creditAccountClosingService;

    @Operation(
            summary = "List the customer's Credit Accounts",
            description = "A page of the customer's Credit Accounts, open and closed, with their figures and cards. "
                    + "Newest first, 20 per page unless `size` says otherwise; a `sort` parameter is ignored."
    )
    @ApiResponse(responseCode = "200", description = "A page of Credit Accounts.")
    @GetMapping("/credit-accounts")
    public ResponseEntity<PagedModel<CreditAccountResponse>> getCreditAccounts(
            Principal principal,

            @PageableDefault(size = 20)
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(creditAccountService.getCreditAccounts(principal.getName(), pageable)));
    }

    @Operation(
            summary = "Get a Credit Account",
            description = "One of the customer's Credit Accounts, with its balance, Credit Limit, Available Credit, "
                    + "interest rate, next statement date, currency, closing time when closed, and cards."
    )
    @ApiResponse(responseCode = "200", description = "The Credit Account.")
    @ApiResponse(responseCode = "400", description = "The account number isn't 14 digits.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number.")
    @GetMapping("/credit-accounts/{accountNumber}")
    public ResponseEntity<CreditAccountResponse> getCreditAccount(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            Principal principal
    ) {
        return ResponseEntity.ok(creditAccountService.getCreditAccount(accountNumber, principal.getName()));
    }

    @Operation(
            summary = "Lower a Credit Account's Credit Limit",
            description = """
                    Lowers the Credit Limit of the Credit Account at once; no Application is needed. The new limit must be
                    below the current one and at least what is owed plus what is on hold, so the Available Credit never drops
                    below zero. A pending Credit Limit Increase stays pending. To raise the limit, apply for a Credit Limit
                    Increase instead.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The Credit Account with its new limit.")
    @ApiResponse(responseCode = "400", description = "Invalid body or account number, or the new limit isn't below the current one.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number.")
    @ApiResponse(responseCode = "409", description = "The new limit is below what is owed plus what is on hold, or the Credit Account is closed.")
    @PutMapping("/credit-accounts/{accountNumber}/credit-limit")
    public ResponseEntity<CreditAccountResponse> lowerCreditLimit(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            @RequestBody
            @Valid
            CreditLimitReductionRequest request,

            Principal principal
    ) {
        return ResponseEntity.ok(creditAccountService.lowerCreditLimit(accountNumber, principal.getName(), request.creditLimit()));
    }

    @Operation(
            summary = "Make a Repayment",
            description = "Pays money from one of the customer's Current Accounts into the Credit Account, to reduce what is "
                    + "owed. `amount` is in the Credit Account's currency and can't exceed what is owed. When the Current Account has "
                    + "another currency, send `lockId` from `POST /api/fx/rate-locks` with the Credit Account's currency as base."
    )
    @ApiResponse(responseCode = "201", description = "Repaid.")
    @ApiResponse(responseCode = "400", description = "Invalid account number, body or `Idempotency-Key`, the source is a Savings Account, `lockId` was "
            + "sent for a same-currency Repayment, or the amount is too small to convert.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number, or no account with the source number.")
    @ApiResponse(responseCode = "409", description = "The amount is more than is owed, the Credit Account is closed, the source is frozen, "
            + "closed or has too low an Available balance, the FX rate lock is missing, expired, used or has the wrong base currency, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/credit-accounts/{accountNumber}/repayments")
    public ResponseEntity<CreditAccountRepaymentResponse> repay(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            @RequestBody
            @Valid
            CreditAccountRepaymentRequest request,

            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditAccountPaymentService.repay(accountNumber, request, idempotencyKey, principal.getName()));
    }

    @Operation(
            summary = "Pay out the credit balance",
            description = "A Payout: when the customer has paid in more than they owe, pays that whole credit balance, less "
                    + "anything on hold, into one of the customer's Current Accounts. When the Current Account has another "
                    + "currency, send `lockId` from `POST /api/fx/rate-locks` with the Credit Account's currency as base."
    )
    @ApiResponse(responseCode = "201", description = "Paid out.")
    @ApiResponse(responseCode = "400", description = "Invalid account number, body or `Idempotency-Key`, the destination is a Savings Account, `lockId` was "
            + "sent for a same-currency Payout, or the amount is too small to convert.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number, or no account with the destination number.")
    @ApiResponse(responseCode = "409", description = "There is no credit balance to pay out, the Credit Account is closed, the destination "
            + "is closed, the FX rate lock is missing, expired, used or has the wrong base currency, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/credit-accounts/{accountNumber}/payouts")
    public ResponseEntity<CreditAccountPayoutResponse> payOut(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            @RequestBody
            @Valid
            CreditAccountPayoutRequest request,

            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditAccountPaymentService.payOut(accountNumber, request, idempotencyKey, principal.getName()));
    }

    @Operation(
            summary = "Get a Payoff Quote",
            description = "The amount that pays off and closes the Credit Account today: the balance plus interest accrued "
                    + "since the last statement. Any statement due by today is written, and any Late Fee charged, first. The quote "
                    + "is valid until the end of the day (UTC) and only while the balance doesn't change. Send its `quoteId` "
                    + "to `POST .../close`."
    )
    @ApiResponse(responseCode = "201", description = "The quote.")
    @ApiResponse(responseCode = "400", description = "The account number isn't 14 digits.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number.")
    @ApiResponse(responseCode = "409", description = "The Credit Account is closed, or has card payments on hold.")
    @PostMapping("/credit-accounts/{accountNumber}/payoff-quotes")
    public ResponseEntity<PayoffQuoteResponse> quotePayoff(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditAccountClosingService.quotePayoff(accountNumber, principal.getName()));
    }

    @Operation(
            summary = "Pay off and close the Credit Account",
            description = "A Payoff: pays the Payoff Quote's amount from one of the customer's Current Accounts, writes a "
                    + "closing statement, and closes the Credit Account and every card on it that isn't already closed. If the customer had paid in "
                    + "more than they owed, the credit balance goes to that account instead. That account then receives any "
                    + "later refunds. When it has another currency, send `lockId` from `POST /api/fx/rate-locks` with the "
                    + "Credit Account's currency as base. A pending Credit Limit Increase on the Credit Account is cancelled."
    )
    @ApiResponse(responseCode = "200", description = "The Credit Account and its cards are closed.")
    @ApiResponse(responseCode = "400", description = "Invalid account number, body or `Idempotency-Key`, the payoff account is a Savings Account, `lockId` "
            + "was sent though nothing is converted, or the amount is too small to convert.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number, or no account with the payoff number.")
    @ApiResponse(responseCode = "409", description = "The quote is unknown, expired, or the amount to pay off changed since it was made; the Credit "
            + "Account is closed or has card payments on hold; the payoff account is frozen, closed or has too low an "
            + "Available balance; the FX rate lock is missing, expired, used or has the wrong base currency; or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/credit-accounts/{accountNumber}/close")
    public ResponseEntity<CreditAccountClosingResponse> close(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            @RequestBody
            @Valid
            CreditAccountClosingRequest request,

            Principal principal
    ) {
        return ResponseEntity.ok(creditAccountClosingService.close(accountNumber, request, idempotencyKey, principal.getName()));
    }

    @Operation(
            summary = "List a Credit Account's transactions",
            description = "A page of the transactions on the Credit Account, newest first, optionally filtered by type and time."
    )
    @ApiResponse(responseCode = "200", description = "A page of transactions.")
    @ApiResponse(responseCode = "400", description = "Invalid account number or filter: a date in the future, or `dateFrom` after `dateTo`.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number.")
    @GetMapping("/credit-accounts/{accountNumber}/transactions")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getTransactions(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            @Valid
            @ModelAttribute
            CreditAccountTransactionFilter filter,

            Principal principal,

            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                creditAccountService.getTransactions(accountNumber, filter, principal.getName(), pageable)));
    }

    @Operation(
            summary = "List a Credit Account's statements",
            description = "A page of the Credit Account's monthly statements. No interest is charged while each statement is paid in "
                    + "full by its due date; otherwise a statement charges interest on its average daily balance at the "
                    + "annual rate. A statement whose minimum payment is missed gets a Late Fee."
    )
    @ApiResponse(responseCode = "200", description = "A page of statements.")
    @ApiResponse(responseCode = "400", description = "The account number isn't 14 digits.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number.")
    @GetMapping("/credit-accounts/{accountNumber}/statements")
    public ResponseEntity<PagedModel<CreditStatementResponse>> getStatements(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            Principal principal,

            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(creditAccountService.getStatements(accountNumber, principal.getName(), pageable)));
    }

    @Operation(
            summary = "Get a Credit Statement",
            description = "One of the customer's monthly Credit Statements."
    )
    @ApiResponse(responseCode = "200", description = "The statement.")
    @ApiResponse(responseCode = "400", description = "The statement reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Statement with this reference.")
    @GetMapping("/credit-statements/{statementReference}")
    public ResponseEntity<CreditStatementResponse> getStatement(
            @Parameter(description = "The statement's 32-character reference.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Statement reference must be 32 hexadecimal characters")
            String statementReference,

            Principal principal
    ) {
        return ResponseEntity.ok(creditAccountService.getStatement(statementReference, principal.getName()));
    }

    @Operation(summary = "List a statement's lines", description = "A page of the transactions in one statement's period, oldest first.")
    @ApiResponse(responseCode = "200", description = "A page of transactions.")
    @ApiResponse(responseCode = "400", description = "The statement reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Statement with this reference.")
    @GetMapping("/credit-statements/{statementReference}/lines")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getStatementLines(
            @Parameter(description = "The statement's 32-character reference.", example = "5d6e7f8091a2b3c4d5e6f708192a3b4c")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Statement reference must be 32 hexadecimal characters")
            String statementReference,

            Principal principal,

            @PageableDefault(sort = "createdAt", direction = Sort.Direction.ASC)
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                creditAccountService.getStatementLines(statementReference, principal.getName(), pageable)));
    }
}
