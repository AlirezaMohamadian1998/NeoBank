package com.neobank.neobank.transaction.transfer;

import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferResponse;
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

    @PostMapping("/{sourceAccountNumber}/transfers")
    public ResponseEntity<TransferResponse> transfer(
            @PathVariable String sourceAccountNumber,
            @RequestBody @Valid TransferRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal principal
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(transferService.transfer(request, sourceAccountNumber, principal.getName(), idempotencyKey));
    }
}
