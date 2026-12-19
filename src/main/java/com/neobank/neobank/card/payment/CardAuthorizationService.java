package com.neobank.neobank.card.payment;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.card.CardRepository;
import com.neobank.neobank.card.payment.dto.CardAuthorizationListItem;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.payment.dto.MerchantCardAuthorizationResponse;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CardAuthorizationService {

    private final LedgerPostingService ledgerPostingService;

    private final IdempotencyService idempotencyService;

    private final CardAuthorizationRepository cardAuthorizationRepository;

    private final CardPurchaseDetailsRepository cardPurchaseDetailsRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final AccountRepository accountRepository;

    private final CardRepository cardRepository;

    private final CreditAccountRepository creditAccountRepository;

    private final InternalAccountRepository internalAccountRepository;

    private final RequestHasher requestHasher;

    private final ObjectMapper objectMapper;

    private final ReferenceGenerator referenceGenerator;

    private final Clock clock;

    private final OutboxService outboxService;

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
            // Held amount, in the card account's currency
            outboxService.record(
                    AggregateType.CARD_AUTHORIZATION,
                    authorization.getReference(),
                    CardAuthorizationReversed.TYPE,
                    CardAuthorizationReversed.VERSION,
                    new CardAuthorizationReversed(
                            authorization.getReference(),
                            authorization.getCard().getOwner().getId(),
                            authorization.getHeldAmount(),
                            authorization.getCard().getLinkedLedgerAccount().getCurrency(),
                            authorization.getMerchantName(),
                            authorization.getCard().getLastFourDigits(),
                            CardAuthorizationReversalReason.RELEASED
                    )
            );
        }

        return CardPaymentMapper.toMerchantCardAuthorizationResponse(authorization, merchantAccountNumber);
    }

    @Transactional(readOnly = true)
    public Page<CardAuthorizationListItem> getAuthorizations(
            String accountNumber,
            EntryDirection direction,
            CardAuthorizationStatus status,
            Boolean purchaseRefunded,
            String customerEmail,
            Pageable pageable
    ) {
        AuthorizationScope scope = resolveScope(accountNumber, customerEmail);

        boolean outgoing = direction != EntryDirection.CREDIT && !scope.cardIds().isEmpty();
        boolean incoming = direction != EntryDirection.DEBIT && !scope.accountNumbersByLedgerId().isEmpty();

        if(!outgoing && !incoming) {
            return Page.empty(newestFirst(pageable));
        }

        // -1 matches no id, so an empty list never reaches the query
        Collection<Long> cardIds = scope.cardIds().isEmpty() ? List.of(-1L) : scope.cardIds();
        Collection<Long> ledgerIds = scope.accountNumbersByLedgerId().isEmpty() ? List.of(-1L) : scope.accountNumbersByLedgerId().keySet();

        return cardAuthorizationRepository.findVisibleTo(
                        cardIds,
                        ledgerIds,
                        outgoing,
                        incoming,
                        status,
                        purchaseRefunded,
                        newestFirst(pageable)
                )
                // a payment with an own card into an own account matches both sides; it is outgoing unless only incoming was asked for
                .map(authorization -> outgoing && scope.cardIds().contains(authorization.getCard().getId())
                        ? CardPaymentMapper.toCardAuthorizationResponse(authorization)
                        : CardPaymentMapper.toMerchantCardAuthorizationResponse(
                                authorization,
                                scope.accountNumbersByLedgerId().get(authorization.getMerchantLedgerAccount().getId())
                        ));
    }

    @Transactional(readOnly = true)
    public CardAuthorizationListItem getAuthorization(String authorizationReference, String customerEmail) {
        CardAuthorization authorization = cardAuthorizationRepository
                .findVisibleByReference(authorizationReference, customerEmail)
                .orElseThrow(() -> new CardAuthorizationNotFoundException("Card authorization not found"));

        // Matches the list: a payment with an own card into an own account is returned from the cardholder's side
        if(authorization.getCard().getOwner().getEmail().equalsIgnoreCase(customerEmail)) {
            return CardPaymentMapper.toCardAuthorizationResponse(authorization);
        }

        Account merchantAccount = accountRepository
                .findByLedgerAccount_Id(authorization.getMerchantLedgerAccount().getId())
                .orElseThrow(() -> new CardAuthorizationNotFoundException("Card authorization not found"));

        return CardPaymentMapper.toMerchantCardAuthorizationResponse(authorization, merchantAccount.getAccountNumber());
    }

    @Transactional
    public void expire(String authorizationReference, Instant now) {
        CardAuthorization authorization = cardAuthorizationRepository.findAndLockByReference(authorizationReference)
                .orElseThrow(() -> new IllegalArgumentException("Card authorization not found"));

        // the merchant may have captured or released it since the job listed it
        if(authorization.getStatus() == CardAuthorizationStatus.AUTHORIZED) {
            authorization.expire(now);
            // Held amount, in the card account's currency
            outboxService.record(
                    AggregateType.CARD_AUTHORIZATION,
                    authorization.getReference(),
                    CardAuthorizationReversed.TYPE,
                    CardAuthorizationReversed.VERSION,
                    new CardAuthorizationReversed(
                            authorization.getReference(),
                            authorization.getCard().getOwner().getId(),
                            authorization.getHeldAmount(),
                            authorization.getCard().getLinkedLedgerAccount().getCurrency(),
                            authorization.getMerchantName(),
                            authorization.getCard().getLastFourDigits(),
                            CardAuthorizationReversalReason.EXPIRED
                    )
            );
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

        // saved before posting: postFxClearing's lookup flushes, and the authorization now points at this purchase
        bankTransactionRepository.save(purchase);

        ledgerPostingService.postDebitFromHold(
                purchase,
                authorization.getCard().getLinkedLedgerAccount(),
                authorization.getHeldAmount(),
                fxInfo == null
                        ? amount.setScale(2, RoundingMode.HALF_EVEN)
                        : fxInfo.convert(amount, CurrencyContext.SOURCE)
        );

        BigDecimal merchantAmount = fxInfo == null
                ? amount.setScale(2, RoundingMode.HALF_EVEN)
                : fxInfo.convert(amount, CurrencyContext.DESTINATION);

        // An outside merchant's payment goes to the settlement Internal Account
        internalAccountRepository.findByLedgerAccount(authorization.getMerchantLedgerAccount()).ifPresentOrElse(
                settlementAccount -> ledgerPostingService.postInternal(purchase, settlementAccount, EntryDirection.CREDIT, merchantAmount),
                () -> ledgerPostingService.post(purchase, authorization.getMerchantLedgerAccount(), EntryDirection.CREDIT, merchantAmount)
        );

        if(fxInfo != null) {
            ledgerPostingService.postFxClearing(purchase);
        }

        ledgerPostingService.complete(purchase);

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

    // the lists are always newest first, so a requested sort is ignored
    private Pageable newestFirst(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Direction.DESC, "createdAt", "id"));
    }

    private AuthorizationScope resolveScope(String accountNumber, String customerEmail) {
        if(accountNumber == null) {
            return new AuthorizationScope(
                    Set.copyOf(cardRepository.findIdsOwnedBy(customerEmail)),
                    accountRepository.findAllByCustomer_Email(customerEmail).stream()
                            .collect(Collectors.toMap(account -> account.getLedgerAccount().getId(), Account::getAccountNumber))
            );
        }

        Optional<Long> ledgerId =
                accountRepository.findLedgerAccountIdByAccountNumberAndCustomerEmail(accountNumber, customerEmail);

        if(ledgerId.isPresent()) {
            return new AuthorizationScope(
                    Set.copyOf(cardRepository.findIdsOwnedByAccount(customerEmail, accountNumber)),
                    Map.of(ledgerId.get(), accountNumber)
            );
        }

        if(creditAccountRepository.existsByAccountNumberAndCustomer_Email(accountNumber, customerEmail)) {
            return new AuthorizationScope(
                    Set.copyOf(cardRepository.findIdsOwnedByAccount(customerEmail, accountNumber)),
                    Map.of()
            );
        }

        throw new AccountNotFoundException();
    }

    private record AuthorizationScope(Set<Long> cardIds, Map<Long, String> accountNumbersByLedgerId) {
    }
}
