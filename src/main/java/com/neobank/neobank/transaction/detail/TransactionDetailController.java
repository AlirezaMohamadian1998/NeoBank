package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.transaction.detail.dto.TransactionDetailResponse;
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

@Tag(name = "Transactions")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/transactions")
public class TransactionDetailController {

    private final TransactionDetailService transactionDetailService;

    @Operation(
            summary = "Get a transaction",
            description = """
                    One transaction that touches the customer's Deposit Accounts or credit accounts, with only the
                    customer's own entries. Beyond the common fields, the shape depends on the type and on the customer's
                    side:

                    - `TRANSFER`, `ACCOUNT_CLOSING_PAYOUT`: the counterparty; a sender sees the recipient, a recipient the sender.
                    - `CARD_PURCHASE`: a Purchase with the card and merchant for the cardholder, a Card Sale for the merchant.
                    - `CARD_REFUND`: a card refund with the card and merchant for the cardholder, a Sale Refund for the merchant.
                    - `LOAN_DISBURSEMENT`: the Loan.
                    - `LOAN_REPAYMENT`: the Loan and the Installment paid.
                    - `LOAN_PAYOFF`: the Loan, what the Payoff paid in principal, interest, Late Fees and penalty interest, and the Installments it settled.
                    - `CREDIT_CARD_INTEREST`, `CREDIT_CARD_LATE_FEE`: the statement that charged it.
                    - `SAVINGS_INTEREST`: the Interest Period and its per-Tier breakdown.
                    - Anything else: the common fields only.
                    """
    )
    @ApiResponse(responseCode = "200", description = "The transaction.")
    @ApiResponse(responseCode = "400", description = "The transaction reference isn't 32 hexadecimal characters.")
    @ApiResponse(responseCode = "404", description = "No transaction with this reference touches the customer's accounts.")
    @GetMapping("/{transactionReference}")
    public ResponseEntity<TransactionDetailResponse> getTransaction(
            @Parameter(description = "The transaction's 32-character reference.", example = "9f1c2d3e4b5a69788796a5b4c3d2e1f0")
            @PathVariable
            @Pattern(regexp = "[a-f0-9]{32}", message = "Transaction reference must be 32 hexadecimal characters")
            String transactionReference,
            Principal principal
    ) {
        return ResponseEntity.ok(transactionDetailService.getTransaction(transactionReference, principal.getName()));
    }
}
