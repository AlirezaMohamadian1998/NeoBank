package com.neobank.neobank.admin;

import com.neobank.neobank.admin.dto.BankTransactionFilter;
import com.neobank.neobank.admin.dto.BankTransactionResponse;
import com.neobank.neobank.admin.dto.BankTransactionSummaryResponse;
import com.neobank.neobank.admin.dto.InternalAccountEntryResponse;
import com.neobank.neobank.admin.dto.InternalAccountResponse;
import com.neobank.neobank.admin.dto.MoneySummaryResponse;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.shared.money.CurrencyCode;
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
import java.time.Instant;
import java.util.List;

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

    @Operation(summary = "List the bank's own accounts", description = "Every Internal Account, one per purpose and currency, with its projected balance.")
    @ApiResponse(responseCode = "200", description = "The accounts, by purpose then currency.")
    @GetMapping("/internal-accounts")
    public ResponseEntity<List<InternalAccountResponse>> getInternalAccounts(Principal principal) {
        return ResponseEntity.ok(adminFinanceService.getInternalAccounts(principal.getName()));
    }

    @Operation(
            summary = "List one bank account's postings",
            description = "A page of the postings on the Internal Account for this purpose and currency, newest first, "
                    + "20 per page unless `size` says otherwise; a `sort` parameter is ignored. No such account gives an empty page."
    )
    @ApiResponse(responseCode = "200", description = "A page of postings.")
    @ApiResponse(responseCode = "400", description = "An unknown purpose or currency.")
    @GetMapping("/internal-accounts/{purpose}/{currency}/entries")
    public ResponseEntity<PagedModel<InternalAccountEntryResponse>> getInternalAccountEntries(
            Principal principal,
            @Parameter(description = "What the account is for.", example = "SETTLEMENT") @PathVariable InternalAccountPurpose purpose,
            @Parameter(description = "The account's currency.", example = "TRY") @PathVariable CurrencyCode currency,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(adminFinanceService.getInternalAccountEntries(principal.getName(), purpose, currency, pageable)));
    }

    @Operation(
            summary = "Summarize the bank's money",
            description = "Per currency, for postings at or after `from` and before `to`: money into and out of the bank, "
                    + "interest and fee income, interest paid, and the net. Summed from the postings themselves, so it never lags. "
                    + "Every currency the bank holds an account in is listed, with zeros when nothing moved in it."
    )
    @ApiResponse(responseCode = "200", description = "One summary per currency, by currency code.")
    @ApiResponse(responseCode = "400", description = "`from` or `to` is missing or not a valid time.")
    @GetMapping("/money-summary")
    public ResponseEntity<List<MoneySummaryResponse>> getMoneySummary(
            Principal principal,
            @Parameter(description = "Start of the period, included.", example = "2026-11-01T00:00:00Z") @RequestParam Instant from,
            @Parameter(description = "End of the period, not included.", example = "2026-12-01T00:00:00Z") @RequestParam Instant to
    ) {
        return ResponseEntity.ok(adminFinanceService.getMoneySummary(principal.getName(), from, to));
    }
}
