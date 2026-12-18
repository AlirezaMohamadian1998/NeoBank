package com.neobank.neobank.application;

import com.neobank.neobank.application.dto.ApplicationResponse;
import com.neobank.neobank.card.credit.dto.CreditCardApplicationRequest;
import com.neobank.neobank.creditaccount.CreditAccountService;
import com.neobank.neobank.creditaccount.dto.CreditLimitIncreaseRequest;
import com.neobank.neobank.loan.LoanService;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Set;

@Tag(name = "Applications")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ApplicationController {

    private final ApplicationService applicationService;

    private final LoanService loanService;

    private final CreditAccountService creditAccountService;

    @Operation(
            summary = "Apply for a Loan",
            description = """
                    Asks the bank to lend `principal`, paid back in `termMonths` equal monthly Installments. Nothing is paid
                    out yet: the Application waits for an Admin to approve or decline it. On Approval the Loan is paid into
                    the disbursement Current Account and its schedule starts that day.

                    - Both accounts must be the customer's Current Accounts, in the same currency, and not frozen or closed.
                    - The term is ${loan.min-term-months} to ${loan.max-term-months} months, and the principal must be within
                      the bank's range for the currency, as in `GET /api/loans/terms`.
                    - The interest rate is fixed now, at the term band's rate, as in `GET /api/loans/preview`.
                    - Only one Loan Application can be pending at a time. It expires after ${application.validity} if nobody
                      decides it; after that the customer can apply again.
                    """
    )
    @ApiResponse(responseCode = "201", description = "The Application, pending.")
    @ApiResponse(responseCode = "400", description = "Invalid body or `Idempotency-Key`, an account is a Savings Account, the accounts' "
            + "currencies differ, or the term or principal is outside the bank's range.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with one of the numbers.")
    @ApiResponse(responseCode = "409", description = "A Loan Application is already pending, an account is frozen or closed, or the "
            + "`Idempotency-Key` was used with a different body.")
    @PostMapping("/loan-applications")
    public ResponseEntity<ApplicationResponse> applyForLoan(
            Principal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid LoanApplicationRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanService.submitLoanApplication(request, principal.getName(), idempotencyKey));
    }

    @Operation(
            summary = "Apply for a credit card",
            description = """
                    Asks the bank for a credit card on a new credit account in `currency`. Nothing is opened yet: the
                    Application waits for an Admin to approve or decline it. On Approval the Admin sets the Credit Limit, and
                    the credit account and an `INACTIVE` card are opened that day.

                    - The interest rate is fixed now, at the currency's rate in `GET /api/credit-cards/terms`.
                    - Only one Credit Card Application can be pending at a time. It expires after ${application.validity} if
                      nobody decides it; after that the customer can apply again.
                    """
    )
    @ApiResponse(responseCode = "201", description = "The Application, pending.")
    @ApiResponse(responseCode = "400", description = "Invalid body or `Idempotency-Key`.")
    @ApiResponse(responseCode = "409", description = "A Credit Card Application is already pending, or the `Idempotency-Key` was used "
            + "with a different body.")
    @PostMapping("/credit-card-applications")
    public ResponseEntity<ApplicationResponse> applyForCreditCard(
            Principal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid CreditCardApplicationRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditAccountService.submitCreditCardApplication(request, principal.getName(), idempotencyKey));
    }

    @Operation(
            summary = "Apply for a higher Credit Limit",
            description = """
                    Asks the bank to raise the Credit Limit of the Credit Account to `requestedCreditLimit`. Nothing
                    changes yet: the Application waits for an Admin, who can approve the requested limit or a lower one that is
                    still above the current limit.

                    - The requested limit must be above the current one, and the Credit Account must be open.
                    - Only one Credit Limit Increase can be pending per Credit Account. It expires after ${application.validity}
                      if nobody decides it; after that the customer can apply again.
                    """
    )
    @ApiResponse(responseCode = "201", description = "The Application, pending.")
    @ApiResponse(responseCode = "400", description = "Invalid body, account number or `Idempotency-Key`, or the requested limit isn't above "
            + "the current one.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number.")
    @ApiResponse(responseCode = "409", description = "A Credit Limit Increase is already pending for the Credit Account, the Credit "
            + "Account is closed, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/credit-accounts/{accountNumber}/credit-limit-increases")
    public ResponseEntity<ApplicationResponse> applyForCreditLimitIncrease(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            Principal principal,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            @RequestBody
            @Valid
            CreditLimitIncreaseRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(creditAccountService.submitCreditLimitIncrease(accountNumber, request, principal.getName(), idempotencyKey));
    }

    @Operation(
            summary = "List the customer's Applications",
            description = "A page of the customer's Applications of every kind and status, newest first, 20 per page unless "
                    + "`size` says otherwise; a `sort` parameter is ignored."
    )
    @ApiResponse(responseCode = "200", description = "A page of Applications.")
    @ApiResponse(responseCode = "400", description = "An unknown `kind` or `status`.")
    @GetMapping("/applications")
    public ResponseEntity<PagedModel<ApplicationResponse>> getApplications(
            Principal principal,
            @Parameter(description = "Only Applications of these kinds; repeat it for several. Left out, every kind is listed.")
            @RequestParam(required = false) Set<ApplicationKind> kind,
            @Parameter(description = "Only Applications in these statuses; repeat it for several, as in `?status=PENDING&status=EXPIRED`. "
                    + "Left out, every status is listed.")
            @RequestParam(required = false) Set<ApplicationStatus> status,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(applicationService.getApplications(principal.getName(), kind, status, pageable)));
    }

    @Operation(summary = "Get an Application", description = "One of the customer's Applications, with what it asks for and where it stands.")
    @ApiResponse(responseCode = "200", description = "The Application.")
    @ApiResponse(responseCode = "400", description = "The Application reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Application with this reference.")
    @GetMapping("/applications/{applicationReference}")
    public ResponseEntity<ApplicationResponse> getApplication(
            @Parameter(description = "The Application's 32-character reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Application reference must be 32 hexadecimal characters")
            String applicationReference,
            Principal principal
    ) {
        return ResponseEntity.ok(applicationService.getApplication(applicationReference, principal.getName()));
    }

    @Operation(
            summary = "Cancel an Application",
            description = "Takes back one of the customer's pending Applications, so an Admin no longer decides it. A cancelled "
                    + "Application stays in the list as `CANCELLED`, and the customer can apply again straight away."
    )
    @ApiResponse(responseCode = "200", description = "The Application, cancelled.")
    @ApiResponse(responseCode = "400", description = "The Application reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "The customer has no Application with this reference.")
    @ApiResponse(responseCode = "409", description = "The Application is no longer pending: it was decided, cancelled or has expired.")
    @PostMapping("/applications/{applicationReference}/cancel")
    public ResponseEntity<ApplicationResponse> cancelApplication(
            @Parameter(description = "The Application's 32-character reference.", example = "3c9e1f7a5b2d4e6f8a0c1b3d5e7f9a2b")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Application reference must be 32 hexadecimal characters")
            String applicationReference,
            Principal principal
    ) {
        return ResponseEntity.ok(applicationService.cancelApplication(applicationReference, principal.getName()));
    }
}
