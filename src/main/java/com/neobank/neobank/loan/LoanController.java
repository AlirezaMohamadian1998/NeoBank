package com.neobank.neobank.loan;

import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
public class LoanController {

    private final LoanService loanService;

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
}
