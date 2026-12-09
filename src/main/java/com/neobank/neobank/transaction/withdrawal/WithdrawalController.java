package com.neobank.neobank.transaction.withdrawal;

import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalResponse;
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
@RequiredArgsConstructor
@RequestMapping("/api/accounts")
public class WithdrawalController {
    private final WithdrawalService withdrawalService;

    @Operation(
            summary = "Withdraw money",
            description = "Takes money out of one of the customer's Deposit Accounts, up to its Available balance. To "
                    + "withdraw another currency, send it as `requestedCurrency` with `lockId` from `POST /api/fx/rate-locks` "
                    + "with that currency as base; the account is debited the converted amount."
    )
    @ApiResponse(responseCode = "201", description = "Withdrawn; the amounts are in the account's currency.")
    @ApiResponse(responseCode = "400", description = "Invalid body or `Idempotency-Key`, `lockId` was sent for a same-currency withdrawal, "
            + "or the amount is too small to convert.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with this number.")
    @ApiResponse(responseCode = "409", description = "The account is frozen or closed, the Available balance is too low, the FX rate "
            + "lock is missing, expired, used or has the wrong base currency, or the `Idempotency-Key` was used with a different body.")
    @PostMapping("/{accountNumber}/withdrawals")
    public ResponseEntity<WithdrawalResponse> withdraw(
            @Parameter(description = "The 14-digit number of the account to take money from.", example = "40281937465012") @PathVariable String accountNumber,
            @RequestBody @Valid WithdrawalRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(withdrawalService.withdraw(request, accountNumber, principal.getName(), idempotencyKey));
    }
}
