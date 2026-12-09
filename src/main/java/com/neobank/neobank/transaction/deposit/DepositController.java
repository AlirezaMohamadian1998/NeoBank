package com.neobank.neobank.transaction.deposit;

import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.deposit.dto.DepositResponse;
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

    @PostMapping("/{accountNumber}/deposits")
    public ResponseEntity<DepositResponse> deposit(
            @PathVariable String accountNumber,
            @RequestBody @Valid DepositRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(depositService.deposit(request, accountNumber, principal.getName(), idempotencyKey));
    }
}
