package com.neobank.neobank.admin;

import com.neobank.neobank.account.dto.AccountResponse;
import com.neobank.neobank.admin.dto.AdminCustomerResponse;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.credit.dto.CreditStatementResponse;
import com.neobank.neobank.card.debit.dto.DebitCardRetrieveResponse;
import com.neobank.neobank.loan.dto.LoanInstallmentResponse;
import com.neobank.neobank.loan.dto.LoanSummaryResponse;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryFilter;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@Tag(name = "Admin customers", description = "For Admins only: each call is recorded in the Audit Log as a view or a search.")
@RestController
@RequestMapping("/api/admin/customers")
@RequiredArgsConstructor
public class AdminCustomerController {

    private final AdminCustomerService adminCustomerService;

    @Operation(
            summary = "Search customers",
            description = "A page of customers whose email or full name contains `query`, ignoring case; every customer "
                    + "when it is left out. Newest first, 20 per page unless `size` says otherwise; a `sort` parameter is ignored."
    )
    @ApiResponse(responseCode = "200", description = "A page of customers.")
    @ApiResponse(responseCode = "400", description = "`query` is longer than 254 characters.")
    @GetMapping
    public ResponseEntity<PagedModel<AdminCustomerResponse>> searchCustomers(
            Principal principal,
            @Parameter(description = "Text to find in the email or full name.", example = "jane")
            @RequestParam(required = false) @Size(max = 254, message = "Query must be at most 254 characters") String query,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(adminCustomerService.searchCustomers(principal.getName(), query, pageable)));
    }

    @Operation(summary = "Get a customer", description = "The customer's profile.")
    @ApiResponse(responseCode = "200", description = "The customer.")
    @ApiResponse(responseCode = "400", description = "The customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference.")
    @GetMapping("/{customerReference}")
    public ResponseEntity<AdminCustomerResponse> getCustomer(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference
    ) {
        return ResponseEntity.ok(adminCustomerService.getCustomer(principal.getName(), customerReference));
    }

    @Operation(summary = "List a customer's Deposit Accounts", description = "Every Deposit Account of the customer, as the customer sees them.")
    @ApiResponse(responseCode = "200", description = "The accounts.")
    @ApiResponse(responseCode = "400", description = "The customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference.")
    @GetMapping("/{customerReference}/accounts")
    public ResponseEntity<List<AccountResponse>> getAccounts(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference
    ) {
        return ResponseEntity.ok(adminCustomerService.getAccounts(principal.getName(), customerReference));
    }

    @Operation(
            summary = "List a customer's transaction history",
            description = "The same lines, filters and sort as `GET /api/transactions` gives the customer."
    )
    @ApiResponse(responseCode = "200", description = "A page of lines.")
    @ApiResponse(responseCode = "400", description = "Invalid customer reference, filter or sort.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference, or the customer has no Deposit Account with `accountNumber`.")
    @GetMapping("/{customerReference}/transactions")
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getTransactions(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference,
            @Valid @ModelAttribute TransactionHistoryFilter filter,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(adminCustomerService.getTransactions(principal.getName(), customerReference, filter, pageable)));
    }

    @Operation(summary = "List a customer's debit cards", description = "Every debit card of the customer, newest first, 20 per page unless `size` says otherwise.")
    @ApiResponse(responseCode = "200", description = "A page of debit cards.")
    @ApiResponse(responseCode = "400", description = "The customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference.")
    @GetMapping("/{customerReference}/debit-cards")
    public ResponseEntity<PagedModel<DebitCardRetrieveResponse>> getDebitCards(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(adminCustomerService.getDebitCards(principal.getName(), customerReference, pageable)));
    }

    @Operation(summary = "List a customer's credit cards", description = "Every credit card of the customer, newest first, 20 per page unless `size` says otherwise.")
    @ApiResponse(responseCode = "200", description = "A page of credit cards.")
    @ApiResponse(responseCode = "400", description = "The customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference.")
    @GetMapping("/{customerReference}/credit-cards")
    public ResponseEntity<PagedModel<CreditCardRetrieveResponse>> getCreditCards(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(adminCustomerService.getCreditCards(principal.getName(), customerReference, pageable)));
    }

    @Operation(summary = "List a credit card's statements", description = "The statements of one of the customer's credit cards, newest first, 20 per page unless `size` says otherwise.")
    @ApiResponse(responseCode = "200", description = "A page of statements.")
    @ApiResponse(responseCode = "400", description = "The customer or card reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference, or the customer has no credit card with this reference.")
    @GetMapping("/{customerReference}/credit-cards/{cardReference}/statements")
    public ResponseEntity<PagedModel<CreditStatementResponse>> getCreditStatements(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference,
            @Parameter(description = "The card's 32-character reference.", example = "7c4e2a9b1d3f5e6a8b0c2d4e6f8a0b1c")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Card reference must be 32 hexadecimal characters") String cardReference,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                adminCustomerService.getCreditStatements(principal.getName(), customerReference, cardReference, pageable)));
    }

    @Operation(summary = "List a customer's Loans", description = "Every Loan of the customer, 20 per page unless `size` says otherwise.")
    @ApiResponse(responseCode = "200", description = "A page of Loans.")
    @ApiResponse(responseCode = "400", description = "The customer reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference.")
    @GetMapping("/{customerReference}/loans")
    public ResponseEntity<PagedModel<LoanSummaryResponse>> getLoans(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(adminCustomerService.getLoans(principal.getName(), customerReference, pageable)));
    }

    @Operation(summary = "List a Loan's Installments", description = "The Installments of one of the customer's Loans, in schedule order, 12 per page unless `size` says otherwise.")
    @ApiResponse(responseCode = "200", description = "A page of Installments.")
    @ApiResponse(responseCode = "400", description = "The customer or Loan reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No customer has this reference, or the customer has no Loan with this reference.")
    @GetMapping("/{customerReference}/loans/{loanReference}/installments")
    public ResponseEntity<PagedModel<LoanInstallmentResponse>> getLoanInstallments(
            Principal principal,
            @Parameter(description = "The customer's 32-character reference.", example = "3f9a1c7e5b2d4f6a8c0e1b3d5f7a9c2e")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Customer reference must be 32 hexadecimal characters") String customerReference,
            @Parameter(description = "The Loan's 32-character reference.", example = "8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b")
            @PathVariable @Pattern(regexp = "[a-f0-9]{32}", message = "Loan reference must be 32 hexadecimal characters") String loanReference,
            @PageableDefault(size = 12) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(
                adminCustomerService.getLoanInstallments(principal.getName(), customerReference, loanReference, pageable)));
    }
}
