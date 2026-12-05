package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountClosingRequest;
import com.neobank.neobank.account.dto.AccountClosingResponse;
import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.account.dto.CreateAccountRequest;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;

    private final AccountClosingService accountClosingService;

    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(
            @RequestBody @Valid CreateAccountRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.createAccount(request, jwt.getSubject()));
    }

    @GetMapping
    public ResponseEntity<List<AccountResponse>> getCurrentCustomerAccounts(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(accountService.getCurrentCustomerAccounts(jwt.getSubject()));
    }

    @GetMapping("/{accountNumber}")
    public ResponseEntity<AccountResponse> getCurrentCustomerAccount(
            @PathVariable String accountNumber,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(accountService.getCurrentCustomerAccount(accountNumber, jwt.getSubject()));
    }

    @PatchMapping("/{accountNumber}/status/{status}")
    public ResponseEntity<AccountResponse> changeAccountStatus(
            @PathVariable String accountNumber,
            @PathVariable LedgerAccountStatus status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(accountService.changeAccountStatus(accountNumber, jwt.getSubject(), status));
    }

    @PostMapping("/{accountNumber}/close")
    public ResponseEntity<AccountClosingResponse> close(
            @PathVariable String accountNumber,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid AccountClosingRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(accountClosingService.close(accountNumber, request, idempotencyKey, jwt.getSubject()));
    }
}
