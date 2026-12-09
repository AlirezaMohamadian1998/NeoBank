package com.neobank.neobank.transaction.history;

import com.neobank.neobank.transaction.history.dto.TransactionHistoryFilter;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@Tag(name = "Transactions")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/transactions")
public class TransactionHistoryController {

    private final TransactionHistoryService transactionHistoryService;

    @Operation(
            summary = "List transaction history",
            description = """
                    A page of lines from the customer's Deposit Accounts, or from one of them with `accountNumber`. Each
                    line is one account's side of a transaction, so a transfer between two of the customer's accounts
                    shows twice. The line's shape depends on the transaction type and side:

                    - `CARD_PURCHASE`: a Purchase for the cardholder (with `merchantName`), a Card Sale for the merchant.
                    - `CARD_REFUND`: a card refund for the cardholder, a Sale Refund for the merchant.
                    - `TRANSFER` and `ACCOUNT_CLOSING_PAYOUT`: with the other party's name.
                    - `LOAN_REPAYMENT`: with the Installment number.
                    - Anything else: the common fields only.

                    Newest first by default. `sort` takes one field, `createdAt` or `appliedAmount`, with `asc` or `desc`.
                    """
    )
    @ApiResponse(responseCode = "200", description = "A page of lines.")
    @ApiResponse(responseCode = "400", description = "Invalid filter or sort: a time in the future, `dateFrom` after `dateTo`, `appliedMin` "
            + "over `appliedMax`, more than one sort field, or another sort field.")
    @ApiResponse(responseCode = "404", description = "The customer has no Deposit Account with `accountNumber`.")
    @GetMapping
    public ResponseEntity<PagedModel<TransactionHistoryItem>> getHistory(
            @Valid @ModelAttribute TransactionHistoryFilter filter,
            Principal principal,
            @PageableDefault(
                    sort = "createdAt",
                    direction = Sort.Direction.DESC
            )
            Pageable pageable
    ) {
        Page<TransactionHistoryItem> page = transactionHistoryService.getHistoryByAccount(
                filter,
                principal.getName(),
                pageable
        );

        return ResponseEntity.ok(new PagedModel<>(page));
    }
}
