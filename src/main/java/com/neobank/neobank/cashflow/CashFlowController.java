package com.neobank.neobank.cashflow;

import com.neobank.neobank.cashflow.dto.AccountCashFlowResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@Tag(name = "Admin customers")
@RestController
@RequestMapping("/api/admin/customers/{customerReference}/cash-flow")
@RequiredArgsConstructor
public class CashFlowController {

    private final CashFlowService cashFlowService;

    @Operation(
            summary = "Show a customer's cash flow",
            description = """
                    Each Deposit Account of the customer, open or closed, newest first, with its balance and the money that came
                    in and went out in each of the last 12 calendar months and the current one so far, in UTC and in the account's
                    own currency, to judge whether the customer can afford credit.

                    - Transfers between the customer's own Deposit Accounts are left out, so moving money to savings isn't counted twice.
                    - Everything else counts: Loan payouts and Collections, credit card Repayments, card spending, interest and fees.
                    - An account opened during these months starts at its opening month, so it has fewer months.
                    - For the transactions behind a month, list the customer's transactions with the account and dates as filters.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The cash flow of each Deposit Account.")
    @ApiResponse(responseCode = "400", description = "The customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference.")
    @GetMapping
    public ResponseEntity<List<AccountCashFlowResponse>> getCashFlow(
            Principal principal,

            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters")
            String customerReference
    ) {
        return ResponseEntity.ok(cashFlowService.getCashFlow(principal.getName(), customerReference));
    }
}
