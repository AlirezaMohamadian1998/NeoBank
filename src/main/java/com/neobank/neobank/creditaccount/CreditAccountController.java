package com.neobank.neobank.creditaccount;

import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Credit Accounts")
@RestController
@RequestMapping("/api/credit-accounts")
@RequiredArgsConstructor
public class CreditAccountController {

    private final CreditAccountService creditAccountService;

    @Operation(
            summary = "List the customer's Credit Accounts",
            description = "A page of the customer's Credit Accounts, open and closed, with their figures and cards. "
                    + "Newest first, 20 per page unless `size` says otherwise; a `sort` parameter is ignored."
    )
    @ApiResponse(responseCode = "200", description = "A page of Credit Accounts.")
    @GetMapping
    public ResponseEntity<PagedModel<CreditAccountResponse>> getCreditAccounts(
            Principal principal,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(creditAccountService.getCreditAccounts(principal.getName(), pageable)));
    }

    @Operation(
            summary = "Get a Credit Account",
            description = "One of the customer's Credit Accounts, with its balance, Credit Limit, Available Credit, "
                    + "interest rate, next statement date, currency, closing time when closed, and cards."
    )
    @ApiResponse(responseCode = "200", description = "The Credit Account.")
    @ApiResponse(responseCode = "400", description = "The account number isn't 14 digits.")
    @ApiResponse(responseCode = "404", description = "The customer has no Credit Account with this number.")
    @GetMapping("/{accountNumber}")
    public ResponseEntity<CreditAccountResponse> getCreditAccount(
            @Parameter(description = "The Credit Account's 14-digit number.", example = "50391827364510")
            @PathVariable
            @Pattern(regexp = "\\d{14}", message = "Account number must be exactly 14 digits")
            String accountNumber,

            Principal principal
    ) {
        return ResponseEntity.ok(creditAccountService.getCreditAccount(accountNumber, principal.getName()));
    }
}
