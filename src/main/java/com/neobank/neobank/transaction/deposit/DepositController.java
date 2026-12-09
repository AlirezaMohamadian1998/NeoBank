package com.neobank.neobank.transaction.deposit;

import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.deposit.dto.DepositResponse;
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

@Tag(name = "Deposit Accounts")
@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class DepositController {

    private final DepositService depositService;

    @Operation(
            summary = "Deposit money",
            description = "Pays money into one of the customer's Deposit Accounts. A frozen account still takes deposits. "
                    + "To deposit another currency, send it as `requestedCurrency` with `lockId` from `POST /api/fx/rate-locks` "
                    + "with that currency as base; the account is credited the converted amount."
    )
    @ApiResponse(responseCode = "201", description = "Deposited; the amounts are in the account's currency.")
    @ApiResponse(responseCode = "400", description = "Invalid body or `Idempotency-Key`, `lockId` was sent for a same-currency deposit, "
            + "or the amount is too small to convert.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with this number.")
    @ApiResponse(responseCode = "409", description = "The account is closed, the FX rate lock is missing, expired, used or has the "
            + "wrong base currency, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/{accountNumber}/deposits")
    public ResponseEntity<DepositResponse> deposit(
            @Parameter(description = "The 14-digit number of the account to pay into.", example = "40281937465012") @PathVariable String accountNumber,
            @RequestBody @Valid DepositRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(depositService.deposit(request, accountNumber, principal.getName(), idempotencyKey));
    }
}
