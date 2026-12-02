package com.neobank.neobank.transaction.history;

import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.history.dto.CardPurchaseHistoryResponse;
import com.neobank.neobank.transaction.history.dto.CardRefundHistoryResponse;
import com.neobank.neobank.transaction.history.dto.LoanRepaymentHistoryResponse;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryResponse;

import java.util.Map;

public class TransactionHistoryMapper {
    public static TransactionHistoryItem toResponse(
            LedgerEntry entry,
            String accountNumber,
            Map<Long, CardPurchaseDetails> cardPurchaseDetailsByTransactionId,
            Map<Long, CardRefundDetails> cardRefundDetailsByTransactionId,
            Map<Long, LoanInstallment> loanInstallmentsByRepaymentTransactionId
    ) {
        if(isCardPurchasePayerEntry(entry)) {
            CardPurchaseDetails cardPurchaseDetails = cardPurchaseDetailsByTransactionId.get(entry.getBankTransaction().getId());

            if(cardPurchaseDetails == null) {
                throw new IllegalStateException(
                        "Card purchase details not found for transaction " + entry.getBankTransaction().getReference()
                );
            }

            return toCardPurchaseResponse(entry, accountNumber, cardPurchaseDetails);
        }

        if(isCardRefundReceiverEntry(entry)) {
            CardRefundDetails cardRefundDetails = cardRefundDetailsByTransactionId.get(entry.getBankTransaction().getId());

            if(cardRefundDetails == null) {
                throw new IllegalStateException(
                        "Card refund details not found for transaction " + entry.getBankTransaction().getReference()
                );
            }

            return toCardRefundResponse(entry, accountNumber, cardRefundDetails);
        }

        if(isLoanRepaymentPayerEntry(entry)) {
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

        boolean isTransferOperationReceiver =
                (entry.getBankTransaction().getTransactionType() == TransactionType.TRANSFER)
                        &&
                        (entry.getDirection() == EntryDirection.CREDIT);

        return new TransactionHistoryResponse(
                accountNumber,
                entry.getReference(),
                entry.getBankTransaction().getReference(),
                entry.getBankTransaction().getTransactionType(),
                entry.getDirection(),
                entry.getAmount(),
                entry.getCurrency(),
                isTransferOperationReceiver ? null : entry.getBankTransaction().getRequestedAmount(),
                isTransferOperationReceiver ? null : entry.getBankTransaction().getRequestedCurrency(),
                entry.getBalanceAfter(),
                entry.getCreatedAt()
        );
    }

    public static boolean isCardPurchasePayerEntry(LedgerEntry entry) {
        return (entry.getBankTransaction().getTransactionType() == TransactionType.CARD_PURCHASE)
                &&
                (entry.getDirection() == EntryDirection.DEBIT);
    }

    public static boolean isCardRefundReceiverEntry(LedgerEntry entry) {
        return (entry.getBankTransaction().getTransactionType() == TransactionType.CARD_REFUND)
                &&
                (entry.getDirection() == EntryDirection.CREDIT);
    }

    public static boolean isLoanRepaymentPayerEntry(LedgerEntry entry) {
        return (entry.getBankTransaction().getTransactionType() == TransactionType.LOAN_REPAYMENT)
                &&
                (entry.getDirection() == EntryDirection.DEBIT);
    }

    private static CardPurchaseHistoryResponse toCardPurchaseResponse(
            LedgerEntry entry,
            String accountNumber,
            CardPurchaseDetails cardPurchaseDetails
    ) {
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
                cardPurchaseDetails.getMerchantName()
        );
    }

    private static CardRefundHistoryResponse toCardRefundResponse(
            LedgerEntry entry,
            String accountNumber,
            CardRefundDetails cardRefundDetails
    ) {
        CardPurchaseDetails cardPurchaseDetails = cardRefundDetails.getCardPurchaseDetails();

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
                cardPurchaseDetails.getMerchantName(),
                cardPurchaseDetails.getBankTransaction().getReference()
        );
    }
}
