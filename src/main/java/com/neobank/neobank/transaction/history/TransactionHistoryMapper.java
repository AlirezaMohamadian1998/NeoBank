package com.neobank.neobank.transaction.history;

import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.history.dto.CardPurchaseHistoryResponse;
import com.neobank.neobank.transaction.history.dto.CardRefundHistoryResponse;
import com.neobank.neobank.transaction.history.dto.CardSaleHistoryResponse;
import com.neobank.neobank.transaction.history.dto.LoanRepaymentHistoryResponse;
import com.neobank.neobank.transaction.history.dto.SaleRefundHistoryResponse;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryResponse;
import com.neobank.neobank.transaction.history.dto.TransferHistoryResponse;

import java.time.Instant;
import java.util.Map;

public class TransactionHistoryMapper {
    public static TransactionHistoryItem toResponse(
            LedgerEntry entry,
            String accountNumber,
            Map<Long, CardPurchaseDetails> cardPurchaseDetailsByTransactionId,
            Map<Long, CardRefundDetails> cardRefundDetailsByTransactionId,
            Map<Long, LoanInstallment> loanInstallmentsByRepaymentTransactionId,
            Map<Long, String> counterpartyNamesByEntryId,
            Map<Long, Instant> authorizedAtByPurchaseTransactionId
    ) {
        if(entry.getBankTransaction().getTransactionType() == TransactionType.CARD_PURCHASE) {
            CardPurchaseDetails cardPurchaseDetails = cardPurchaseDetailsByTransactionId.get(entry.getBankTransaction().getId());

            if(cardPurchaseDetails == null) {
                throw new IllegalStateException(
                        "Card purchase details not found for transaction " + entry.getBankTransaction().getReference()
                );
            }

            boolean refunded = entry.getBankTransaction().getStatus() == TransactionStatus.REFUNDED;

            // purchases made before authorizations existed were authorized and captured at once
            Instant authorizedAt = authorizedAtByPurchaseTransactionId.getOrDefault(
                    entry.getBankTransaction().getId(), entry.getBankTransaction().getCreatedAt());

            // The credit side of a card purchase is the merchant's sale.
            if(entry.getDirection() == EntryDirection.CREDIT) {
                return new CardSaleHistoryResponse(
                        accountNumber,
                        entry.getReference(),
                        entry.getBankTransaction().getReference(),
                        entry.getBankTransaction().getTransactionType(),
                        entry.getDirection(),
                        entry.getAmount(),
                        entry.getCurrency(),
                        entry.getBankTransaction().getRequestedAmount(),
                        entry.getBankTransaction().getRequestedCurrency(),
                        entry.getBalanceAfter(),
                        entry.getCreatedAt(),
                        authorizedAt,
                        refunded
                );
            }

            return new CardPurchaseHistoryResponse(
                    accountNumber,
                    entry.getReference(),
                    entry.getBankTransaction().getReference(),
                    entry.getBankTransaction().getTransactionType(),
                    entry.getDirection(),
                    entry.getAmount(),
                    entry.getCurrency(),
                    entry.getBankTransaction().getRequestedAmount(),
                    entry.getBankTransaction().getRequestedCurrency(),
                    entry.getBalanceAfter(),
                    entry.getCreatedAt(),
                    authorizedAt,
                    cardPurchaseDetails.getMerchantName(),
                    refunded
            );
        }

        if(entry.getBankTransaction().getTransactionType() == TransactionType.CARD_REFUND) {
            CardRefundDetails cardRefundDetails = cardRefundDetailsByTransactionId.get(entry.getBankTransaction().getId());

            if(cardRefundDetails == null) {
                throw new IllegalStateException(
                        "Card refund details not found for transaction " + entry.getBankTransaction().getReference()
                );
            }

            CardPurchaseDetails refundedPurchase = cardRefundDetails.getCardPurchaseDetails();

            // The debit side of a refund is the merchant paying it back.
            if(entry.getDirection() == EntryDirection.DEBIT) {
                return new SaleRefundHistoryResponse(
                        accountNumber,
                        entry.getReference(),
                        entry.getBankTransaction().getReference(),
                        entry.getBankTransaction().getTransactionType(),
                        entry.getDirection(),
                        entry.getAmount(),
                        entry.getCurrency(),
                        entry.getBankTransaction().getRequestedAmount(),
                        entry.getBankTransaction().getRequestedCurrency(),
                        entry.getBalanceAfter(),
                        entry.getCreatedAt(),
                        refundedPurchase.getBankTransaction().getReference()
                );
            }

            return new CardRefundHistoryResponse(
                    accountNumber,
                    entry.getReference(),
                    entry.getBankTransaction().getReference(),
                    entry.getBankTransaction().getTransactionType(),
                    entry.getDirection(),
                    entry.getAmount(),
                    entry.getCurrency(),
                    entry.getBankTransaction().getRequestedAmount(),
                    entry.getBankTransaction().getRequestedCurrency(),
                    entry.getBalanceAfter(),
                    entry.getCreatedAt(),
                    refundedPurchase.getMerchantName(),
                    refundedPurchase.getBankTransaction().getReference()
            );
        }

        if(entry.getBankTransaction().getTransactionType() == TransactionType.LOAN_REPAYMENT) {
            LoanInstallment installment = loanInstallmentsByRepaymentTransactionId.get(entry.getBankTransaction().getId());

            if(installment == null) {
                throw new IllegalStateException(
                        "Loan installment not found for transaction " + entry.getBankTransaction().getReference()
                );
            }

            return new LoanRepaymentHistoryResponse(
                    accountNumber,
                    entry.getReference(),
                    entry.getBankTransaction().getReference(),
                    entry.getBankTransaction().getTransactionType(),
                    entry.getDirection(),
                    entry.getAmount(),
                    entry.getCurrency(),
                    entry.getBankTransaction().getRequestedAmount(),
                    entry.getBankTransaction().getRequestedCurrency(),
                    entry.getBalanceAfter(),
                    entry.getCreatedAt(),
                    installment.getInstallmentNumber()
            );
        }

        // a closing payout moves money between two of the customer's accounts, so it shows like a transfer
        if(entry.getBankTransaction().getTransactionType() == TransactionType.TRANSFER
                || entry.getBankTransaction().getTransactionType() == TransactionType.ACCOUNT_CLOSING_PAYOUT) {
            String counterpartyName = counterpartyNamesByEntryId.get(entry.getId());

            if(counterpartyName == null) {
                throw new IllegalStateException(
                        "Transfer counterparty not found for transaction " + entry.getBankTransaction().getReference()
                );
            }

            boolean isReceiver = entry.getDirection() == EntryDirection.CREDIT;

            return new TransferHistoryResponse(
                    accountNumber,
                    entry.getReference(),
                    entry.getBankTransaction().getReference(),
                    entry.getBankTransaction().getTransactionType(),
                    entry.getDirection(),
                    entry.getAmount(),
                    entry.getCurrency(),
                    isReceiver ? null : entry.getBankTransaction().getRequestedAmount(),
                    isReceiver ? null : entry.getBankTransaction().getRequestedCurrency(),
                    entry.getBalanceAfter(),
                    entry.getCreatedAt(),
                    counterpartyName
            );
        }

        return new TransactionHistoryResponse(
                accountNumber,
                entry.getReference(),
                entry.getBankTransaction().getReference(),
                entry.getBankTransaction().getTransactionType(),
                entry.getDirection(),
                entry.getAmount(),
                entry.getCurrency(),
                entry.getBankTransaction().getRequestedAmount(),
                entry.getBankTransaction().getRequestedCurrency(),
                entry.getBalanceAfter(),
                entry.getCreatedAt()
        );
    }
}
