package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.Card;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.payment.dto.MerchantCardAuthorizationResponse;
import com.neobank.neobank.card.payment.dto.CardRefundResponse;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import lombok.experimental.UtilityClass;

@UtilityClass
public class CardPaymentMapper {
    public static CardAuthorizationResponse toCardAuthorizationResponse(CardAuthorization authorization) {
        Card card = authorization.getCard();
        BankTransaction purchase = authorization.getPurchaseTransaction();

        return new CardAuthorizationResponse(
                authorization.getReference(),
                authorization.getStatus(),
                EntryDirection.DEBIT,
                authorization.getAmount(),
                authorization.getCurrency(),
                authorization.getHeldAmount(),
                card.getLinkedLedgerAccount().getCurrency(),
                authorization.getMerchantName(),
                card.getLastFourDigits(),
                card.getCardReference(),
                card.getLinkedAccountNumber(),
                authorization.getCreatedAt(),
                authorization.getExpiresAt(),
                purchase == null ? null : purchase.getRequestedAmount(),
                purchase == null ? null : purchase.getReference(),
                authorization.isPurchaseRefunded()
        );
    }

    public static MerchantCardAuthorizationResponse toMerchantCardAuthorizationResponse(
            CardAuthorization authorization,
            String merchantAccountNumber
    ) {
        BankTransaction purchase = authorization.getPurchaseTransaction();

        return new MerchantCardAuthorizationResponse(
                authorization.getReference(),
                authorization.getStatus(),
                EntryDirection.CREDIT,
                merchantAccountNumber,
                authorization.getAmount(),
                authorization.getCurrency(),
                authorization.getMerchantName(),
                authorization.getCard().getLastFourDigits(),
                authorization.getCreatedAt(),
                authorization.getExpiresAt(),
                purchase == null ? null : purchase.getRequestedAmount(),
                purchase == null ? null : purchase.getReference(),
                authorization.isPurchaseRefunded()
        );
    }

    public static CardCaptureResponse toCardCaptureResponse(CardAuthorization authorization, String merchantAccountNumber) {
        BankTransaction purchase = authorization.getPurchaseTransaction();
        LedgerEntry merchantEntry = purchase.getEntry(EntryDirection.CREDIT);

        return new CardCaptureResponse(
                authorization.getReference(),
                purchase.getReference(),
                authorization.getAmount(),
                purchase.getRequestedAmount(),
                purchase.getRequestedCurrency(),
                merchantEntry.getAmount(),
                merchantEntry.getCurrency(),
                merchantEntry.getBalanceAfter(),
                authorization.getMerchantName(),
                merchantAccountNumber,
                authorization.getCard().getLastFourDigits(),
                purchase.getCreatedAt()
        );
    }

    public static CardRefundResponse toCardRefundResponse(
            CardRefundDetails cardRefundDetails,
            LedgerEntry merchantEntry,
            String merchantAccountNumber
    ) {
        BankTransaction refundTransaction = cardRefundDetails.getBankTransaction();
        CardPurchaseDetails cardPurchaseDetails = cardRefundDetails.getCardPurchaseDetails();

        return new CardRefundResponse(
                refundTransaction.getReference(),
                cardPurchaseDetails.getBankTransaction().getReference(),
                refundTransaction.getRequestedAmount(),
                refundTransaction.getRequestedCurrency(),
                merchantEntry.getAmount(),
                merchantEntry.getCurrency(),
                merchantEntry.getBalanceAfter(),
                cardPurchaseDetails.getMerchantName(),
                merchantAccountNumber,
                cardPurchaseDetails.getCardLastFourDigits(),
                refundTransaction.getCreatedAt()
        );
    }
}
