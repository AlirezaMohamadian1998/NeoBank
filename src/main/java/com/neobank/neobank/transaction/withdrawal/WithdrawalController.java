package com.neobank.neobank.transaction.withdrawal;

import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalResponse;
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

    @PostMapping("/{accountNumber}/withdrawals")
    public ResponseEntity<WithdrawalResponse> withdraw(
            @PathVariable String accountNumber,
            @RequestBody @Valid WithdrawalRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(withdrawalService.withdraw(request, accountNumber, principal.getName(), idempotencyKey));
    }
}
