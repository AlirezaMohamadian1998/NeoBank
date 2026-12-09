package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.transaction.detail.dto.TransactionDetailResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Transactions")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/transactions")
public class TransactionDetailController {

    private final TransactionDetailService transactionDetailService;

    @GetMapping("/{transactionReference}")
    public ResponseEntity<TransactionDetailResponse> getTransaction(
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Transaction reference must be 32 hexadecimal characters")
            String transactionReference,
            Principal principal
    ) {
        return ResponseEntity.ok(transactionDetailService.getTransaction(transactionReference, principal.getName()));
    }
}
