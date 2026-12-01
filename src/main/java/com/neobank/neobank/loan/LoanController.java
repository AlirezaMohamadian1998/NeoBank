package com.neobank.neobank.loan;

import com.neobank.neobank.loan.collection.LoanCollectionService;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentRequest;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.loan.payoff.LoanPayoffService;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffQuoteResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
public class LoanController {

    private final LoanService loanService;

    private final LoanCollectionService loanCollectionService;

    private final LoanPayoffService loanPayoffService;

    @PostMapping
    public ResponseEntity<LoanResponse> applyForLoan(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid LoanApplicationRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanService.applyForLoan(request, jwt.getSubject(), idempotencyKey));
    }

    @GetMapping
    public ResponseEntity<PagedModel<LoanSummaryResponse>> getLoans(
            @AuthenticationPrincipal Jwt jwt,
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(loanService.getLoans(jwt.getSubject(), pageable)));
    }

    @GetMapping("/{loanReference}")
    public ResponseEntity<LoanResponse> getLoan(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(loanService.getLoan(loanReference, jwt.getSubject()));
    }

    @PostMapping("/{loanReference}/repayments")
    public ResponseEntity<LoanResponse> repay(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid LoanRepaymentRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanCollectionService.repay(loanReference, request, jwt.getSubject(), idempotencyKey));
    }

    @PostMapping("/{loanReference}/payoff-quotes")
    public ResponseEntity<LoanPayoffQuoteResponse> quotePayoff(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanPayoffService.quotePayoff(loanReference, jwt.getSubject()));
    }

    @PostMapping("/{loanReference}/payoff")
    public ResponseEntity<LoanResponse> payOff(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid LoanPayoffRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(loanPayoffService.payOff(loanReference, request, jwt.getSubject(), idempotencyKey));
    }

    @PutMapping("/{loanReference}/repayment-account")
    public ResponseEntity<LoanResponse> changeRepaymentAccount(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @RequestBody @Valid LoanRepaymentAccountChangeRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(loanService.changeRepaymentAccount(loanReference, request, jwt.getSubject()));
    }

    @GetMapping("/{loanReference}/installments")
    public ResponseEntity<PagedModel<LoanInstallmentResponse>> getInstallments(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters")
            String loanReference,
            @AuthenticationPrincipal Jwt jwt,
            @PageableDefault(size = 12) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(loanService.getInstallments(loanReference, jwt.getSubject(), pageable)));
    }
}
