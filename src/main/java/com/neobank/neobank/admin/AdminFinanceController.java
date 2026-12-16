package com.neobank.neobank.admin;

import com.neobank.neobank.admin.dto.BankTransactionFilter;
import com.neobank.neobank.admin.dto.BankTransactionResponse;
import com.neobank.neobank.admin.dto.BankTransactionSummaryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Tag(name = "Admin finance", description = "For Admins only: the bank's money as a whole. Each call is recorded in the Audit Log as a view or a search.")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminFinanceController {

    private final AdminFinanceService adminFinanceService;

    @Operation(
            summary = "List every transaction",
            description = "A page of every transaction in the bank, customers' and the bank's own (interest, fees), newest first, "
                    + "20 per page unless `size` says otherwise; a `sort` parameter is ignored."
    )
    @ApiResponse(responseCode = "200", description = "A page of transactions.")
    @ApiResponse(responseCode = "400", description = "Invalid filter: a time in the future, `dateFrom` after `dateTo`, or a malformed customer reference.")
    @ApiResponse(responseCode = "404", description = "No customer has `customerReference`.")
    @GetMapping("/transactions")
    public ResponseEntity<PagedModel<BankTransactionSummaryResponse>> getTransactions(
            Principal principal,
            @Valid @ModelAttribute BankTransactionFilter filter,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(adminFinanceService.getTransactions(principal.getName(), filter, pageable)));
    }

    @Operation(summary = "Get a transaction", description = "Any transaction with every leg, the bank's own included, and who owns each account.")
    @ApiResponse(responseCode = "200", description = "The transaction.")
    @ApiResponse(responseCode = "400", description = "The reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No transaction has this reference.")
    @GetMapping("/transactions/{transactionReference}")
    public ResponseEntity<BankTransactionResponse> getTransaction(
            Principal principal,
            @Parameter(description = "The transaction's 32-character reference.", example = "9b2e4d6f8a0c1e3b5d7f9a2c4e6b8d0f")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Transaction reference must be 32 hexadecimal characters") String transactionReference
    ) {
        return ResponseEntity.ok(adminFinanceService.getTransaction(principal.getName(), transactionReference));
    }
}
