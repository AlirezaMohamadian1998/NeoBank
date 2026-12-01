package com.neobank.neobank.transaction.history;

import com.neobank.neobank.card.payment.CardPurchaseDetails;
import com.neobank.neobank.card.payment.CardRefundDetails;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.history.dto.CardPurchaseHistoryResponse;
import com.neobank.neobank.transaction.history.dto.CardRefundHistoryResponse;
import com.neobank.neobank.transaction.history.dto.LoanHistoryResponse;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryResponse;

import java.util.Map;

public class TransactionHistoryMapper {
    public static TransactionHistoryItem toResponse(
            LedgerEntry entry,
            String accountNumber,
            Map<Long, CardPurchaseDetails> cardPurchaseDetailsByTransactionId,
            Map<Long, CardRefundDetails> cardRefundDetailsByTransactionId,
            Map<Long, Loan> loansByDisbursementTransactionId,
            Map<Long, LoanInstallment> loanInstallmentsByRepaymentTransactionId,
            Map<Long, Loan> loansByPayoffTransactionId
    ) {
        if(isLoanPayoffPayerEntry(entry)) {
            Loan loan = loansByPayoffTransactionId.get(entry.getBankTransaction().getId());

            if(loan == null) {
                throw new IllegalStateException(
                        "Loan not found for payoff transaction " + entry.getBankTransaction().getReference()
                );
            }

            return toLoanResponse(entry, accountNumber, loan.getLoanReference(), null);
        }

        if(isLoanDisbursementReceiverEntry(entry)) {
            Loan loan = loansByDisbursementTransactionId.get(entry.getBankTransaction().getId());

            if(loan == null) {
                throw new IllegalStateException(
                        "Loan not found for disbursement transaction " + entry.getBankTransaction().getReference()
                );
            }

            return toLoanResponse(entry, accountNumber, loan.getLoanReference(), null);
        }

        if(isLoanRepaymentPayerEntry(entry)) {
            LoanInstallment installment = loanInstallmentsByRepaymentTransactionId.get(entry.getBankTransaction().getId());

            if(installment == null) {
                throw new IllegalStateException(
                        "Loan installment not found for transaction " + entry.getBankTransaction().getReference()
                );
            }

            return toLoanResponse(entry, accountNumber, installment.getLoan().getLoanReference(), installment.getInstallmentNumber());
        }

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

    public static boolean isLoanDisbursementReceiverEntry(LedgerEntry entry) {
        return (entry.getBankTransaction().getTransactionType() == TransactionType.LOAN_DISBURSEMENT)
                &&
                (entry.getDirection() == EntryDirection.CREDIT);
    }

    public static boolean isLoanRepaymentPayerEntry(LedgerEntry entry) {
        return (entry.getBankTransaction().getTransactionType() == TransactionType.LOAN_REPAYMENT)
                &&
                (entry.getDirection() == EntryDirection.DEBIT);
    }

    public static boolean isLoanPayoffPayerEntry(LedgerEntry entry) {
        return (entry.getBankTransaction().getTransactionType() == TransactionType.LOAN_PAYOFF)
                &&
                (entry.getDirection() == EntryDirection.DEBIT);
    }

    public static boolean isCardRefundReceiverEntry(LedgerEntry entry) {
        return (entry.getBankTransaction().getTransactionType() == TransactionType.CARD_REFUND)
                &&
                (entry.getDirection() == EntryDirection.CREDIT);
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
                cardPurchaseDetails.getMerchantName(),
                cardPurchaseDetails.getCardReference(),
                cardPurchaseDetails.getCardLastFourDigits()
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
                cardPurchaseDetails.getCardReference(),
                cardPurchaseDetails.getCardLastFourDigits(),
                cardPurchaseDetails.getBankTransaction().getReference()
        );
    }

    private static LoanHistoryResponse toLoanResponse(
            LedgerEntry entry,
            String accountNumber,
            String loanReference,
            Integer installmentNumber
    ) {
        return new LoanHistoryResponse(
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
                loanReference,
                installmentNumber
        );
    }
}
