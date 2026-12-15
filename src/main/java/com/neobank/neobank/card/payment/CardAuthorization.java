package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.Card;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.persistence.BaseEntity;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.FxInfo;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "card_authorizations")
public class CardAuthorization extends BaseEntity {

    @Column(nullable = false, unique = true, updatable = false, length = 32)
    private String reference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "card_id", nullable = false, updatable = false)
    private Card card;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "merchant_ledger_account_id", nullable = false, updatable = false)
    private LedgerAccount merchantLedgerAccount;

    @Column(nullable = false, updatable = false, length = 128)
    private String merchantName;

    @Column(updatable = false)
    private String note;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private CurrencyCode currency;

    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST)
    @JoinColumn(name = "fx_info_id", updatable = false, unique = true)
    private FxInfo fxInfo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CardAuthorizationStatus status;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_transaction_id", unique = true)
    private BankTransaction purchaseTransaction;

    public static CardAuthorization createNew(
            String reference,
            Card card,
            LedgerAccount merchantLedgerAccount,
            String merchantName,
            String note,
            BigDecimal amount,
            CurrencyCode currency,
            FxInfo fxInfo,
            Instant expiresAt
    ) {
        if(reference == null || !reference.matches("[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Reference must be exactly 32 hexadecimal characters");
        }

        if(card == null) {
            throw new IllegalArgumentException("Card must not be null");
        }

        if(merchantLedgerAccount == null) {
            throw new IllegalArgumentException("Merchant ledger account must not be null");
        }

        if(merchantName == null || merchantName.isBlank() || merchantName.length() > 128) {
            throw new IllegalArgumentException("Merchant name must not be blank or exceed 128 characters");
        }

        if(note != null && (note.isBlank() || note.length() > 255)) {
            throw new IllegalArgumentException("Note must not be blank or exceed 255 characters");
        }

        if(amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero");
        }

        if(currency == null) {
            throw new IllegalArgumentException("Currency must not be null");
        }

        if(expiresAt == null) {
            throw new IllegalArgumentException("Expiry must not be null");
        }

        if(fxInfo == null && currency != card.getLinkedLedgerAccount().getCurrency()) {
            throw new IllegalArgumentException("Authorization in another currency than the card's account needs FX rates");
        }

        CardAuthorization authorization = new CardAuthorization();
        authorization.reference = reference;
        authorization.card = card;
        authorization.merchantLedgerAccount = merchantLedgerAccount;
        authorization.merchantName = merchantName;
        authorization.note = note;
        authorization.amount = amount.setScale(2, RoundingMode.UNNECESSARY);
        authorization.currency = currency;
        authorization.fxInfo = fxInfo;
        authorization.status = CardAuthorizationStatus.AUTHORIZED;
        authorization.expiresAt = expiresAt;

        card.getLinkedLedgerAccount().hold(authorization.getHeldAmount());

        return authorization;
    }

    // What the hold reserves on the card's account: the amount in that account's currency, at the authorization's rate.
    public BigDecimal getHeldAmount() {
        return fxInfo == null
                ? amount.setScale(2, RoundingMode.HALF_EVEN)
                : fxInfo.convert(amount, CurrencyContext.SOURCE);
    }

    // The purchase is created for the captured amount and stays pending here: posting its debit releases the hold.
    public void capture(BankTransaction purchase, Instant now) {
        if(purchase == null
                || purchase.getTransactionType() != TransactionType.CARD_PURCHASE
                || purchase.getStatus() != TransactionStatus.PENDING
                || purchase.getRequestedCurrency() != currency) {
            throw new IllegalArgumentException("Purchase must be a pending card purchase in the authorization's currency");
        }

        ensureAuthorized();

        if(isExpired(now)) {
            throw new InvalidCardAuthorizationStatusException("Card authorization has expired");
        }

        if(purchase.getRequestedAmount().compareTo(amount) > 0) {
            throw new InvalidCardCaptureException(
                    "Captured amount exceeds the authorized amount of " + amount.toPlainString()
            );
        }

        purchaseTransaction = purchase;
        status = CardAuthorizationStatus.CAPTURED;
    }

    public void release() {
        ensureAuthorized();

        card.getLinkedLedgerAccount().releaseHold(getHeldAmount());
        status = CardAuthorizationStatus.RELEASED;
    }

    public void expire(Instant now) {
        ensureAuthorized();

        if(!isExpired(now)) {
            throw new IllegalStateException("Card authorization has not expired yet");
        }

        card.getLinkedLedgerAccount().releaseHold(getHeldAmount());
        status = CardAuthorizationStatus.EXPIRED;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    // Only the Purchase can be refunded; the authorization stays CAPTURED
    public boolean isPurchaseRefunded() {
        return purchaseTransaction != null && purchaseTransaction.getStatus() == TransactionStatus.REFUNDED;
    }

    private void ensureAuthorized() {
        if(status != CardAuthorizationStatus.AUTHORIZED) {
            throw new InvalidCardAuthorizationStatusException(
                    "Card authorization is " + status.name().toLowerCase()
            );
        }
    }
}
