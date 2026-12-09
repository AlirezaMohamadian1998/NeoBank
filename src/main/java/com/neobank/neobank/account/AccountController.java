package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountClosingRequest;
import com.neobank.neobank.account.dto.AccountClosingResponse;
import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.account.dto.CreateAccountRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@Tag(name = "Deposit Accounts")
@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;

    private final AccountClosingService accountClosingService;

    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(
            @RequestBody @Valid CreateAccountRequest request,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.createAccount(request, principal.getName()));
    }

    @GetMapping
    public ResponseEntity<List<AccountResponse>> getCurrentCustomerAccounts(Principal principal) {
        return ResponseEntity.ok(accountService.getCurrentCustomerAccounts(principal.getName()));
    }

    @GetMapping("/{accountNumber}")
    public ResponseEntity<AccountResponse> getCurrentCustomerAccount(
            @PathVariable String accountNumber,
            Principal principal
    ) {
        return ResponseEntity.ok(accountService.getCurrentCustomerAccount(accountNumber, principal.getName()));
    }

    @PostMapping("/{accountNumber}/freeze")
    public ResponseEntity<AccountResponse> freeze(@PathVariable String accountNumber, Principal principal) {
        return ResponseEntity.ok(accountService.freeze(accountNumber, principal.getName()));
    }

    @PostMapping("/{accountNumber}/unfreeze")
    public ResponseEntity<AccountResponse> unfreeze(@PathVariable String accountNumber, Principal principal) {
        return ResponseEntity.ok(accountService.unfreeze(accountNumber, principal.getName()));
    }

    @PostMapping("/{accountNumber}/close")
    public ResponseEntity<AccountClosingResponse> close(
            @PathVariable String accountNumber,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid AccountClosingRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(accountClosingService.close(accountNumber, request, idempotencyKey, principal.getName()));
    }
}
