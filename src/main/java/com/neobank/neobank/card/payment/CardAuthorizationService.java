package com.neobank.neobank.card.payment;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.payment.dto.MerchantCardAuthorizationResponse;
import com.neobank.neobank.idempotency.*;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CardAuthorizationService {

    private final LedgerPostingService ledgerPostingService;

    private final IdempotencyService idempotencyService;

    private final CardAuthorizationRepository cardAuthorizationRepository;

    private final CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    private final AccountRepository accountRepository;

    private final RequestHasher requestHasher;

    private final ObjectMapper objectMapper;

    private final ReferenceGenerator referenceGenerator;

    private final Clock clock;

    @Transactional
    @Retryable(
            delay = 200,
            maxDelay = 4000,
            maxRetries = 4,
            multiplier = 2,
            jitter = 50,
            includes = {
                    IdempotencyKeyRaceException.class,
                    ConcurrencyFailureException.class
            }
    )
    public CardCaptureResponse captureForMerchant(
            String merchantAccountNumber,
            String authorizationReference,
            BigDecimal amount,
            String idempotencyKey,
            String customerEmail
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query of the transaction, for the same reason as in CardRefundService.
        CardAuthorization authorization = cardAuthorizationRepository.findAndLockByReference(authorizationReference)
                .orElseThrow(() -> new CardAuthorizationNotFoundException("Card authorization not found"));

        Account merchantAccount = findMerchantAccountOf(authorization, merchantAccountNumber, customerEmail);

        CardCaptureCanonicalRequest canonicalRequest = new CardCaptureCanonicalRequest(
                TransactionType.CARD_PURCHASE,
                merchantAccountNumber,
                authorizationReference,
                amount.setScale(2, RoundingMode.UNNECESSARY)
        );

        String requestHash = requestHasher.hashRequest(objectMapper.writeValueAsString(canonicalRequest));

        Optional<IdempotencyRecord> idempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(idempotencyRecord.isPresent()) {
            return CardPaymentMapper.toCardCaptureResponse(authorization, merchantAccountNumber);
        }

        capture(authorization, amount);

        idempotencyService.save(
                IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        merchantAccount.getCustomer(),
                        authorization.getPurchaseTransaction().getReference()
                )
        );

        return CardPaymentMapper.toCardCaptureResponse(authorization, merchantAccountNumber);
    }

    @Transactional
    @Retryable(
            delay = 200,
            maxDelay = 4000,
            maxRetries = 4,
            multiplier = 2,
            jitter = 50,
            includes = ConcurrencyFailureException.class
    )
    public MerchantCardAuthorizationResponse releaseForMerchant(
            String merchantAccountNumber,
            String authorizationReference,
            String customerEmail
    ) {
        CardAuthorization authorization = cardAuthorizationRepository.findAndLockByReference(authorizationReference)
                .orElseThrow(() -> new CardAuthorizationNotFoundException("Card authorization not found"));

        findMerchantAccountOf(authorization, merchantAccountNumber, customerEmail);

        // Releasing again changes nothing, so a repeated request gets the same answer instead of an error.
        if(authorization.getStatus() != CardAuthorizationStatus.RELEASED) {
            authorization.release();
        }

        return CardPaymentMapper.toMerchantCardAuthorizationResponse(authorization);
    }

    @Transactional
    public void expire(String authorizationReference, Instant now) {
        CardAuthorization authorization = cardAuthorizationRepository.findAndLockByReference(authorizationReference)
                .orElseThrow(() -> new IllegalArgumentException("Card authorization not found"));

        // the merchant may have captured or released it since the job listed it
        if(authorization.getStatus() == CardAuthorizationStatus.AUTHORIZED) {
            authorization.expire(now);
        }
    }

    /**
     * Turns the authorization's hold into a completed purchase of the given amount, at the authorization's rates.
     * It does not check who is asking; callers authorize before calling it.
     */
    void capture(CardAuthorization authorization, BigDecimal amount) {
        FxInfo fxInfo = authorization.getFxInfo();

        BankTransaction purchase = BankTransaction.createNew(
                amount,
                authorization.getCurrency(),
                TransactionType.CARD_PURCHASE,
                referenceGenerator.generate(),
                authorization.getNote()
        );

        if(fxInfo != null) {
            purchase.addFxInfo(fxInfo);
        }

        authorization.capture(purchase, Instant.now(clock));

        ledgerPostingService.post(
                purchase,
                authorization.getCard().getLinkedLedgerAccount(),
                EntryDirection.DEBIT,
                amount.multiply(fxInfo == null ? BigDecimal.ONE : fxInfo.getRate(CurrencyContext.SOURCE))
                        .setScale(2, RoundingMode.HALF_EVEN)
        );

        ledgerPostingService.post(
                purchase,
                authorization.getMerchantLedgerAccount(),
                EntryDirection.CREDIT,
                amount.multiply(fxInfo == null ? BigDecimal.ONE : fxInfo.getRate(CurrencyContext.DESTINATION))
                        .setScale(2, RoundingMode.HALF_EVEN)
        );

        purchase.complete();

        cardPurchaseDetailsRepository.save(
                CardPurchaseDetails.createNew(
                        purchase,
                        authorization.getMerchantName(),
                        authorization.getCard().getCardReference(),
                        authorization.getCard().getLastFourDigits()
                )
        );
    }

    private Account findMerchantAccountOf(CardAuthorization authorization, String merchantAccountNumber, String customerEmail) {
        Account merchantAccount =
                accountRepository.findByAccountNumberAndCustomer_Email(merchantAccountNumber, customerEmail)
                        .orElseThrow(() -> new AccountNotFoundException("Merchant's account not found"));

        // Same response as an unknown reference, so merchants cannot probe other merchants' authorizations.
        if(!authorization.getMerchantLedgerAccount().getId().equals(merchantAccount.getLedgerAccount().getId())) {
            throw new CardAuthorizationNotFoundException("Card authorization not found");
        }

        return merchantAccount;
    }
}
