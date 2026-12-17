package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountClosingRequest;
import com.neobank.neobank.account.dto.AccountClosingResponse;
import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.account.dto.CreateAccountRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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

    @Operation(
            summary = "Open a Deposit Account",
            description = "Opens a Current Account or Savings Account in one currency, with a zero balance. "
                    + "A Savings Account earns Savings Interest and can't fund cards or loans."
    )
    @ApiResponse(responseCode = "201", description = "The account is open.")
    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(
            @RequestBody @Valid CreateAccountRequest request,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.createAccount(request, principal.getName()));
    }

    @Operation(summary = "List the customer's Deposit Accounts", description = "All of the signed-in customer's Deposit Accounts, closed ones included, newest first.")
    @ApiResponse(responseCode = "200", description = "The accounts.")
    @GetMapping
    public ResponseEntity<List<AccountResponse>> getCurrentCustomerAccounts(Principal principal) {
        return ResponseEntity.ok(accountService.getCurrentCustomerAccounts(principal.getName()));
    }

    @Operation(summary = "Get a Deposit Account", description = "One of the signed-in customer's Deposit Accounts, with its Ledger balance and Available balance.")
    @ApiResponse(responseCode = "200", description = "The account.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with this number.")
    @GetMapping("/{accountNumber}")
    public ResponseEntity<AccountResponse> getCurrentCustomerAccount(
            @Parameter(description = "The account's 14-digit number.", example = "40281937465012") @PathVariable String accountNumber,
            Principal principal
    ) {
        return ResponseEntity.ok(accountService.getCurrentCustomerAccount(accountNumber, principal.getName()));
    }

    @Operation(
            summary = "Freeze a Deposit Account",
            description = "Stops money leaving the account until it is unfrozen. Money can still come in, and a Savings "
                    + "Account's Accrued Interest keeps growing."
    )
    @ApiResponse(responseCode = "200", description = "The account, now frozen.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with this number.")
    @ApiResponse(responseCode = "409", description = "The account is already frozen, or closed.")
    @PostMapping("/{accountNumber}/freeze")
    public ResponseEntity<AccountResponse> freeze(
            @Parameter(description = "The account's 14-digit number.", example = "40281937465012") @PathVariable String accountNumber,
            Principal principal
    ) {
        return ResponseEntity.ok(accountService.freeze(accountNumber, principal.getName()));
    }

    @Operation(summary = "Unfreeze a Deposit Account", description = "Lets money leave a frozen account again.")
    @ApiResponse(responseCode = "200", description = "The account, active again.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with this number.")
    @ApiResponse(responseCode = "409", description = "The account isn't frozen, or is closed.")
    @PostMapping("/{accountNumber}/unfreeze")
    public ResponseEntity<AccountResponse> unfreeze(
            @Parameter(description = "The account's 14-digit number.", example = "40281937465012") @PathVariable String accountNumber,
            Principal principal
    ) {
        return ResponseEntity.ok(accountService.unfreeze(accountNumber, principal.getName()));
    }

    @Operation(
            summary = "Close a Deposit Account",
            description = "Closes the account for good and pays its whole Ledger balance into a Payout Account, another "
                    + "of the customer's accounts, which also receives anything owed to the closed account later. When "
                    + "the Payout Account has another currency, send `lockId` from `POST /api/fx/rate-locks` with the "
                    + "closing account's currency as base. The account must not be frozen, have card payments on hold or "
                    + "waiting for capture, or repay an active loan."
    )
    @ApiResponse(responseCode = "200", description = "The account is closed; `payout` is left out when the balance was zero.")
    @ApiResponse(responseCode = "400", description = "Invalid body or `Idempotency-Key`, the Payout Account is the account itself, "
            + "`lockId` was sent though nothing is converted, or the balance is too small to convert.")
    @ApiResponse(responseCode = "404", description = "The customer has no account, or no Payout Account, with this number.")
    @ApiResponse(responseCode = "409", description = "The account is frozen or closed, the Payout Account is closed, the account has "
            + "card payments on hold or waiting for capture, repays an active loan or is used by a pending Loan Application, the FX rate lock is missing, "
            + "expired, used or has the wrong base currency, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/{accountNumber}/close")
    public ResponseEntity<AccountClosingResponse> close(
            @Parameter(description = "The 14-digit number of the account to close.", example = "40281937465012") @PathVariable String accountNumber,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody @Valid AccountClosingRequest request,
            Principal principal
    ) {
        return ResponseEntity.ok(accountClosingService.close(accountNumber, request, idempotencyKey, principal.getName()));
    }
}
