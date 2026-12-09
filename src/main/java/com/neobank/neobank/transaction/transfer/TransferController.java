package com.neobank.neobank.transaction.transfer;

import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferResponse;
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
public class TransferController {

    private final TransferService transferService;

    @Operation(
            summary = "Transfer money",
            description = "Moves money from one of the customer's Deposit Accounts to any other Deposit Account at the bank, "
                    + "the customer's own or someone else's, up to the source's Available balance. The amount is in "
                    + "`currency`. When `currency` and the two accounts' currencies are not all the same, send `lockId` "
                    + "from `POST /api/fx/rate-locks` with `currency` as base. A frozen destination still takes the money."
    )
    @ApiResponse(responseCode = "201", description = "Transferred.")
    @ApiResponse(responseCode = "400", description = "Invalid body or `Idempotency-Key`, the destination is the source, `lockId` was "
            + "sent though nothing is converted, or the amount is too small to convert.")
    @ApiResponse(responseCode = "404", description = "The customer has no account with the source number, or no account has the destination number.")
    @ApiResponse(responseCode = "409", description = "The source is frozen or closed, the destination is closed, the Available balance "
            + "is too low, the FX rate lock is missing, expired, used or has the wrong base currency, or the "
            + "`Idempotency-Key` was used with a different body.")
    @PostMapping("/{sourceAccountNumber}/transfers")
    public ResponseEntity<TransferResponse> transfer(
            @Parameter(description = "The 14-digit number of the customer's account to send from.", example = "40281937465012") @PathVariable String sourceAccountNumber,
            @RequestBody @Valid TransferRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(transferService.transfer(request, sourceAccountNumber, principal.getName(), idempotencyKey));
    }
}
