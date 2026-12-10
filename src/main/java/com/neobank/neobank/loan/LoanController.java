package com.neobank.neobank.loan;

import com.neobank.neobank.loan.collection.LoanCollectionService;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentRequest;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanPreviewResponse;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.loan.dto.LoanTermsResponse;
import com.neobank.neobank.loan.payoff.LoanPayoffService;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffQuoteResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import com.neobank.neobank.shared.money.CurrencyCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;

@Tag(name = "Loans")
@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
public class LoanController {

    private final LoanService loanService;

    private final LoanCollectionService loanCollectionService;

    private final LoanPayoffService loanPayoffService;

    @Operation(
            summary = "Show the terms of a new Loan",
            description = """
                    The term range, limits, rates and fees a Loan taken now gets.

                    - The fixed annual interest rate is that of the first rate band whose `maxTermMonths` reaches the term.
                    - An Installment still unpaid `lateFeeGraceDays` days after its due date is charged the currency's `lateFee`.
                    - An Overdue Installment also accrues penalty interest each day on its amount, at the Loan's rate plus
                      `penaltyInterestMargin`.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The terms.")
    @GetMapping("/terms")
    public ResponseEntity<LoanTermsResponse> getLoanTerms() {
        return ResponseEntity.ok(loanService.getTerms());
    }

    @Operation(
            summary = "Preview a Loan",
            description = """
                    What a Loan with these values would cost, worked out the way applying for it does, so a Loan taken
                    with the same values gets exactly these amounts. Nothing is saved.

                    - The rate is that of the term's band, as in `GET /api/loans/terms`.
                    - The term and principal must be within the bank's range for the currency, as when applying.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The preview.")
    @ApiResponse(responseCode = "400", description = "A value is missing or invalid, or the term or principal is outside the bank's range.")
    @GetMapping("/preview")
    public ResponseEntity<LoanPreviewResponse> previewLoan(
            @Parameter(description = "The Loan's currency.", example = "USD")
            @RequestParam CurrencyCode currency,
            @Parameter(description = "The amount to borrow, with at most 2 decimals.", example = "12000.00")
            @RequestParam
            @Positive(message = "Principal must be a positive number")
            @Digits(integer = 17, fraction = 2, message = "Principal must be a valid decimal number")
            BigDecimal principal,
            @Parameter(description = "The number of monthly Installments.", example = "24")
            @RequestParam
            @Positive(message = "Term must be a positive number of months")
            int termMonths
    ) {
        return ResponseEntity.ok(loanService.previewLoan(currency, principal, termMonths));
    }

    @Operation(
            summary = "Take a Loan",
            description = """
                    Lends `principal` and pays it into the disbursement Current Account at once (the Disbursement). The
                    Loan is paid back in `termMonths` equal monthly Installments, collected from the repayment Current
                    Account. Both accounts must be the customer's, in the same currency, which becomes the Loan's.

                    - The term is ${loan.min-term-months} to ${loan.max-term-months} months; the fixed annual interest rate depends on the term and currency.
                    - The principal must be within the bank's minimum and maximum for the currency.
                    - A customer can have at most ${loan.max-active-loans} active Loans, and none with an Overdue Installment.
                    """
    )
    @ApiResponse(responseCode = "201", description = "The Loan is disbursed.")
    @ApiResponse(responseCode = "400", description = "Invalid body or `Idempotency-Key`, an account is a Savings Account, the accounts' "
            + "currencies differ, or the term or principal is outside the bank's range.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with one of the numbers.")
    @ApiResponse(responseCode = "409", description = "The customer already has the most active Loans or an Overdue Installment, an account "
            + "is frozen or closed, or the `Idempotency-Key` was used with a different body.")
    @PostMapping
    public ResponseEntity<LoanResponse> applyForLoan(
            Principal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid LoanApplicationRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanService.applyForLoan(request, principal.getName(), idempotencyKey));
    }

    @Operation(summary = "List the customer's Loans", description = "A page of the customer's Loans, active and paid off.")
    @ApiResponse(responseCode = "200", description = "A page of Loans.")
    @GetMapping
    public ResponseEntity<PagedModel<LoanSummaryResponse>> getLoans(
            Principal principal,
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(loanService.getLoans(principal.getName(), pageable)));
    }

    @Operation(summary = "Get a Loan", description = "One of the customer's Loans, with what is left to pay and its next Installment.")
    @ApiResponse(responseCode = "200", description = "The Loan.")
    @ApiResponse(responseCode = "400", description = "The Loan reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Loan with this reference.")
    @GetMapping("/{loanReference}")
    public ResponseEntity<LoanResponse> getLoan(
            @Parameter(description = "The Loan's 32-character reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            Principal principal
    ) {
        return ResponseEntity.ok(loanService.getLoan(loanReference, principal.getName()));
    }

    @Operation(
            summary = "Make a Repayment",
            description = """
                    Pays Installments now from the Loan's repayment account, instead of waiting for the daily Collection.
                    Installments are paid whole, with any Late Fee and penalty interest they have run up.

                    - `DUE_AND_OVERDUE`: every Installment due today or overdue.
                    - `DUE_OVERDUE_AND_CURRENT`: those, plus the next one not yet due.
                    """
    )
    @ApiResponse(responseCode = "201", description = "Repaid; the Loan afterwards.")
    @ApiResponse(responseCode = "400", description = "Invalid body, Loan reference or `Idempotency-Key`.")
    @ApiResponse(responseCode = "404", description = "The customer has no Loan with this reference.")
    @ApiResponse(responseCode = "409", description = "The Loan is paid off, there is nothing to repay in `scope`, the repayment account is "
            + "frozen, closed or lacks the Available balance, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/{loanReference}/repayments")
    public ResponseEntity<LoanResponse> repay(
            @Parameter(description = "The Loan's 32-character reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid LoanRepaymentRequest request,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanCollectionService.repay(loanReference, request, principal.getName(), idempotencyKey));
    }

    @Operation(
            summary = "Get a Payoff Quote",
            description = "The amount that pays off the whole Loan today: Overdue Installments with their Late Fees and "
                    + "penalty interest, the current period's Installment in full, and the principal left after it. The quote "
                    + "is valid until the end of the day (UTC) and only while the Loan doesn't change. Send its `quoteId` to "
                    + "`POST .../payoff`."
    )
    @ApiResponse(responseCode = "201", description = "The quote.")
    @ApiResponse(responseCode = "400", description = "The Loan reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Loan with this reference.")
    @ApiResponse(responseCode = "409", description = "The Loan is already paid off.")
    @PostMapping("/{loanReference}/payoff-quotes")
    public ResponseEntity<LoanPayoffQuoteResponse> quotePayoff(
            @Parameter(description = "The Loan's 32-character reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanPayoffService.quotePayoff(loanReference, principal.getName()));
    }

    @Operation(
            summary = "Pay off a Loan",
            description = "A Payoff: pays the Payoff Quote's amount from the repayment account, or from another of the "
                    + "customer's Current Accounts in the Loan's currency, and marks the Loan `PAID_OFF`."
    )
    @ApiResponse(responseCode = "201", description = "Paid off; the Loan afterwards.")
    @ApiResponse(responseCode = "400", description = "Invalid body, Loan reference or `Idempotency-Key`, or the payoff account is a Savings "
            + "Account or in another currency.")
    @ApiResponse(responseCode = "404", description = "The customer has no Loan with this reference, or no account with the payoff number.")
    @ApiResponse(responseCode = "409", description = "The Loan is already paid off; the quote is unknown, expired, or the Loan changed since "
            + "it was made; the payoff account is frozen, closed or lacks the Available balance; or the `Idempotency-Key` was "
            + "used with a different body.")
    @PostMapping("/{loanReference}/payoff")
    public ResponseEntity<LoanResponse> payOff(
            @Parameter(description = "The Loan's 32-character reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid LoanPayoffRequest request,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanPayoffService.payOff(loanReference, request, principal.getName(), idempotencyKey));
    }

    @Operation(
            summary = "Change a Loan's repayment account",
            description = "Sets the Current Account that Collections and Repayments take money from. It must be the "
                    + "customer's, in the Loan's currency."
    )
    @ApiResponse(responseCode = "200", description = "The Loan with its new repayment account.")
    @ApiResponse(responseCode = "400", description = "Invalid body or Loan reference, or the account is a Savings Account or in another currency.")
    @ApiResponse(responseCode = "404", description = "The customer has no Loan with this reference, or no account with this number.")
    @ApiResponse(responseCode = "409", description = "The Loan is paid off, or the account is frozen or closed.")
    @PutMapping("/{loanReference}/repayment-account")
    public ResponseEntity<LoanResponse> changeRepaymentAccount(
            @Parameter(description = "The Loan's 32-character reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @RequestBody @Valid LoanRepaymentAccountChangeRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(loanService.changeRepaymentAccount(loanReference, request, principal.getName()));
    }

    @Operation(
            summary = "List a Loan's Installments",
            description = "A page of the Loan's Installments in schedule order, 12 per page unless `size` says otherwise. "
                    + "An Installment unpaid past its due date runs up penalty interest at the Loan's annual rate plus a margin of "
                    + "${loan.penalty-interest-margin} (a fraction), and a Late Fee after ${loan.late-fee-grace-days} days."
    )
    @ApiResponse(responseCode = "200", description = "A page of Installments.")
    @ApiResponse(responseCode = "400", description = "The Loan reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Loan with this reference.")
    @GetMapping("/{loanReference}/installments")
    public ResponseEntity<PagedModel<LoanInstallmentResponse>> getInstallments(
            @Parameter(description = "The Loan's 32-character reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            Principal principal,
            @PageableDefault(size = 12) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(loanService.getInstallments(loanReference, principal.getName(), pageable)));
    }
}
