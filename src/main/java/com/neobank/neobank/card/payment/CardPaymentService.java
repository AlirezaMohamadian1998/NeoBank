package com.neobank.neobank.card.payment;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.card.Card;
import com.neobank.neobank.card.CardExpiredException;
import com.neobank.neobank.card.CardNotFoundException;
import com.neobank.neobank.card.CardRepository;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.limit.CardDailySpendRaceException;
import com.neobank.neobank.card.limit.CardDailySpendService;
import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.idempotency.*;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.AccountClosedException;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountRepository;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CardPaymentService {

    private final FxRateService fxRateService;

    private final IdempotencyService idempotencyService;

    private final CardAuthorizationRepository cardAuthorizationRepository;

    private final CardAuthorizationService cardAuthorizationService;

    private final CardRepository cardRepository;

    private final AccountRepository accountRepository;

    private final LedgerAccountRepository ledgerAccountRepository;

    private final InternalAccountRepository internalAccountRepository;

    private final RequestHasher requestHasher;

    private final ObjectMapper objectMapper;

    private final ReferenceGenerator referenceGenerator;

    private final Clock clock;

    private final CardDailySpendService cardDailySpendService;

    private final CardAuthorizationProperties cardAuthorizationProperties;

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
                    CardDailySpendRaceException.class,
                    ConcurrencyFailureException.class
            }
    )
    public CardAuthorizationResponse authorizePayment(
            String cardReference,
            CardPurchaseRequest request,
            String idempotencyKey,
            String customerEmail
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        Card card =
                cardRepository.findByCardReference(cardReference)
                        .filter(found -> found.getOwner().getEmail().equalsIgnoreCase(customerEmail))
                        .orElseThrow(() -> new CardNotFoundException("Card not found"));

        boolean isExternalMerchant = request.merchantAccountNumber() == null;

        LedgerAccount destinationLedgerAccount =
                isExternalMerchant
                        ? internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, request.currency())
                        .orElseThrow(() -> new IllegalStateException("Settlement account is not configured for " + request.currency()))
                        .getLedgerAccount()
                        : findMerchantLedgerForShare(request.merchantAccountNumber());

        if(destinationLedgerAccount.getId().equals(card.getLinkedLedgerAccount().getId())) {
            throw new InvalidCardPaymentException("Merchant's account and the card's funding account cannot be same");
        }

        boolean isCrossCurrency =
                (request.currency() != card.getLinkedLedgerAccount().getCurrency())
                        || (!isExternalMerchant && request.currency() != destinationLedgerAccount.getCurrency());

        CardPurchaseCanonicalRequest canonicalRequest = new CardPurchaseCanonicalRequest(
                TransactionType.CARD_PURCHASE,
                cardReference,
                request.merchantAccountNumber(),
                request.merchantName(),
                request.amount(),
                request.currency(),
                request.note()
        );

        String normalizedNote = canonicalRequest.note();
        String requestHash = requestHasher.hashRequest(objectMapper.writeValueAsString(canonicalRequest));

        Optional<IdempotencyRecord> idempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(idempotencyRecord.isPresent()) {
            return CardPaymentMapper.toCardAuthorizationResponse(
                    cardAuthorizationRepository.findByReference(idempotencyRecord.get().getResultReference())
                            .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"))
            );
        }

        if(card.isExpired(YearMonth.now(clock))) {
            throw new CardExpiredException("Card is Expired");
        }

        if(card.getStatus() != CardStatus.ACTIVE) {
            throw new CardNotActiveException("Card must be active for purchase");
        }

        card.getLinkedLedgerAccount().ensureCanDebit();

        // a hold for a closed merchant account could never be captured
        if(destinationLedgerAccount.getStatus() == LedgerAccountStatus.CLOSED) {
            throw new AccountClosedException("Merchant's account is closed");
        }

        FxInfo fxInfo = null;

        if(isCrossCurrency) {
            Map<CurrencyCode, BigDecimal> rates = fxRateService.getRates(request.currency());

            fxInfo = FxInfo.createNew(
                    null,
                    Set.of(
                            FxRate.createNew(
                                    CurrencyContext.REQUEST,
                                    request.currency(),
                                    rates.get(request.currency())
                            ),
                            FxRate.createNew(
                                    CurrencyContext.DESTINATION,
                                    destinationLedgerAccount.getCurrency(),
                                    rates.get(destinationLedgerAccount.getCurrency())
                            ),
                            FxRate.createNew(
                                    CurrencyContext.SOURCE,
                                    card.getLinkedLedgerAccount().getCurrency(),
                                    rates.get(card.getLinkedLedgerAccount().getCurrency())
                            )
                    )
            );
        }

        CardAuthorization authorization = CardAuthorization.createNew(
                referenceGenerator.generate(),
                card,
                destinationLedgerAccount,
                request.merchantName(),
                normalizedNote.isEmpty() ? null : normalizedNote,
                request.amount(),
                request.currency(),
                fxInfo,
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS).plus(cardAuthorizationProperties.holdDuration())
        );

        cardDailySpendService.recordSpend(card, LocalDate.now(clock), authorization.getHeldAmount());

        cardAuthorizationRepository.save(authorization);

        // Held amount, in the card account's currency
        outboxService.record(
                AggregateType.CARD_AUTHORIZATION,
                authorization.getReference(),
                CardAuthorized.TYPE,
                CardAuthorized.VERSION,
                new CardAuthorized(
                        authorization.getReference(),
                        card.getOwner().getId(),
                        authorization.getHeldAmount(),
                        card.getLinkedLedgerAccount().getCurrency(),
                        authorization.getMerchantName(),
                        card.getLastFourDigits()
                )
        );

        // An outside merchant has no way to capture later, so its payment is captured at once.
        if(isExternalMerchant) {
            cardAuthorizationService.capture(authorization, request.amount());
        }

        idempotencyService.save(
                IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        card.getOwner(),
                        authorization.getReference()
                )
        );

        return CardPaymentMapper.toCardAuthorizationResponse(authorization);
    }

    // closing locks the account row for update, so this shared lock makes a payment and a closing of the merchant wait for each other;
    // the ledger is read with a lock too, so it shows a closing that committed while this transaction waited
    private LedgerAccount findMerchantLedgerForShare(String merchantAccountNumber) {
        Account merchantAccount = accountRepository.findForShareByAccountNumber(merchantAccountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Merchant's account not found"));

        return ledgerAccountRepository.findForShareById(merchantAccount.getLedgerAccount().getId()).orElseThrow();
    }
}
