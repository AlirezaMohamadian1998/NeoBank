package com.neobank.neobank.card.credit;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTermsResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTransactionFilter;
import com.neobank.neobank.card.credit.dto.CreditStatementResponse;
import com.neobank.neobank.card.issuing.CardIssuer;
import com.neobank.neobank.card.issuing.IssuedCard;
import com.neobank.neobank.card.limit.CardDailySpendService;
import com.neobank.neobank.card.limit.CardLimitProperties;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsUpdateRequest;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountProperties;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.creditaccount.CreditStatement;
import com.neobank.neobank.creditaccount.CreditStatementNotFoundException;
import com.neobank.neobank.creditaccount.CreditStatementRepository;
import com.neobank.neobank.creditaccount.CreditStatementService;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import com.neobank.neobank.transaction.history.LedgerEntrySpecifications;
import com.neobank.neobank.transaction.history.TransactionHistoryItemAssembler;
import com.neobank.neobank.transaction.history.TransactionHistorySortHelper;
import com.neobank.neobank.transaction.history.dto.TransactionHistoryItem;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CreditCardService {

    private final CreditCardRepository creditCardRepository;

    private final CreditAccountRepository creditAccountRepository;

    private final CreditStatementRepository creditStatementRepository;

    private final CreditStatementService creditStatementService;

    private final LedgerEntryRepository ledgerEntryRepository;

    private final TransactionHistoryItemAssembler transactionHistoryItemAssembler;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final ReferenceGenerator referenceGenerator;

    private final CardIssuer cardIssuer;

    private final CardLimitProperties cardLimitProperties;

    private final CreditAccountProperties creditAccountProperties;

    private final CardDailySpendService cardDailySpendService;

    private final Clock clock;

    private final AuditLogService auditLogService;

    @Transactional
    public CreditCard issueCard(CreditAccount creditAccount) {
        return issueCard(creditAccount, cardLimitProperties.getDefaultLimits(creditAccount.getCurrency()));
    }

    @Transactional
    @Retryable(
            maxRetries = 4,
            delay = 200,
            multiplier = 2,
            maxDelay = 4000,
            jitter = 50,
            includes = {
                    ConcurrencyFailureException.class,
                    IdempotencyKeyRaceException.class
            }
    )
    public CreditCardRetrieveResponse replaceCreditCard(String cardReference, String email, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // Locked first, so a parallel replacement's card is visible to the check for a card in use below
        CreditAccount creditAccount = creditAccountRepository.findAndLockByCardReferenceAndCustomerEmail(cardReference, email)
                .orElseThrow(() -> new CreditCardNotFoundException("Credit card not found"));

        String requestHash = requestHasher.hashRequest(String.join("|", "REPLACE_CREDIT_CARD", cardReference));

        Optional<IdempotencyRecord> existingIdempotencyRecord = idempotencyService.findAndValidateRecord(idempotencyKey, email, requestHash);

        if(existingIdempotencyRecord.isPresent()) {
            return getCreditCard(existingIdempotencyRecord.get().getResultReference(), email);
        }

        CreditCard oldCard = findOwnedCreditCard(cardReference, email);

        if(oldCard.getStatus() != CardStatus.BLOCKED && oldCard.getStatus() != CardStatus.CLOSED) {
            throw new CreditCardNotReplaceableException("Only a blocked or closed credit card can be replaced");
        }

        creditAccount.ensureOpen();

        // Nothing marks a card as replaced, so a usable card on the same credit account means it already was
        if(creditCardRepository.existsByCreditAccountAndStatusNotIn(creditAccount, EnumSet.of(CardStatus.BLOCKED, CardStatus.CLOSED))) {
            throw new CreditCardNotReplaceableException("This credit account already has a card in use");
        }

        CardSpendingLimits spendingLimits = oldCard.getSpendingLimits();
        CreditCard replacement = issueCard(
                creditAccount,
                CardSpendingLimits.createNew(spendingLimits.getPerTransactionLimit(), spendingLimits.getDailyLimit())
        );

        idempotencyService.save(IdempotencyRecord.createNew(idempotencyKey, requestHash, creditAccount.getCustomer(), replacement.getCardReference()));

        auditLogService.recordChange(
                email,
                AuditEventType.CARD_REPLACED,
                AuditTargetType.CREDIT_CARD,
                cardReference,
                cardReference,
                replacement.getCardReference()
        );

        return CreditCardMapper.toRetrieveResponse(replacement, BigDecimal.ZERO);
    }

    @Transactional(readOnly = true)
    public CreditCardRetrieveResponse getCreditCard(String cardReference, String email) {
        CreditCard creditCard = findOwnedCreditCard(cardReference, email);

        BigDecimal spentToday = cardDailySpendService.getAmountSpent(creditCard, LocalDate.now(clock));

        return CreditCardMapper.toRetrieveResponse(creditCard, spentToday);
    }

    public CreditCardTermsResponse getTerms() {
        return CreditCardMapper.toTermsResponse(creditAccountProperties);
    }

    @Transactional(readOnly = true)
    public Page<CreditCardRetrieveResponse> getCreditCards(String email, Set<CardStatus> statuses, Pageable pageable) {
        Page<CreditCard> creditCards = creditCardRepository.findAllByCreditAccount_Customer_EmailAndStatusInOrderByCreatedAtDescIdDesc(
                email,
                statuses == null || statuses.isEmpty() ? EnumSet.allOf(CardStatus.class) : statuses,
                pageable
        );

        Map<Long, BigDecimal> spentTodayByCardId =
                cardDailySpendService.getAmountSpentPerCard(creditCards.getContent(), LocalDate.now(clock));

        return creditCards.map(creditCard ->
                CreditCardMapper.toRetrieveResponse(creditCard, spentTodayByCardId.get(creditCard.getId()))
        );
    }

    @Transactional
    public CreditCardRetrieveResponse updateSpendingLimits(String cardReference, String email, CardSpendingLimitsUpdateRequest request) {
        CreditCard creditCard = findOwnedCreditCard(cardReference, email);

        CardSpendingLimits newLimits = CardSpendingLimits.createNew(request.perTransactionLimit(), request.dailyLimit());
        CardSpendingLimits maximum = cardLimitProperties.getMaximumLimits(creditCard.getCreditAccount().getCurrency());

        CardSpendingLimits oldLimits = creditCard.getSpendingLimits();
        creditCard.changeSpendingLimits(newLimits, maximum);
        auditLogService.recordChange(email, AuditEventType.CARD_SPENDING_LIMITS_CHANGED, AuditTargetType.CREDIT_CARD, cardReference, oldLimits, newLimits);

        CreditCard savedCreditCard = creditCardRepository.save(creditCard);
        BigDecimal spentToday = cardDailySpendService.getAmountSpent(savedCreditCard, LocalDate.now(clock));

        return CreditCardMapper.toRetrieveResponse(savedCreditCard, spentToday);
    }

    @Transactional
    public CreditCardRetrieveResponse changeCardStatus(String cardReference, String email, CardStatus targetStatus) {
        CreditCard creditCard = findOwnedCreditCard(cardReference, email);

        CardStatus oldStatus = creditCard.getStatus();
        creditCard.changeStatus(targetStatus, YearMonth.now(clock));
        auditLogService.recordChange(email, AuditEventType.CARD_STATUS_CHANGED, AuditTargetType.CREDIT_CARD, cardReference, oldStatus, targetStatus);

        CreditCard savedCreditCard = creditCardRepository.save(creditCard);
        BigDecimal spentToday = cardDailySpendService.getAmountSpent(savedCreditCard, LocalDate.now(clock));

        return CreditCardMapper.toRetrieveResponse(savedCreditCard, spentToday);
    }

    @Transactional(readOnly = true)
    public Page<CreditStatementResponse> getStatements(String cardReference, String email, Pageable pageable) {
        CreditAccount creditAccount = findOwnedCreditCard(cardReference, email).getCreditAccount();

        LocalDate today = LocalDate.now(clock);

        return creditStatementRepository.findByCreditAccountOrderByStatementDateDesc(creditAccount, pageable)
                .map(statement -> CreditCardMapper.toStatementResponse(statement, creditStatementService.getPaymentsTowardStatement(statement), today));
    }

    @Transactional(readOnly = true)
    public CreditStatementResponse getStatement(String cardReference, String statementReference, String email) {
        CreditAccount creditAccount = findOwnedCreditCard(cardReference, email).getCreditAccount();

        return creditStatementRepository.findByStatementReferenceAndCreditAccount(statementReference, creditAccount)
                .map(statement -> CreditCardMapper.toStatementResponse(statement, creditStatementService.getPaymentsTowardStatement(statement), LocalDate.now(clock)))
                .orElseThrow(() -> new CreditStatementNotFoundException("Credit statement not found"));
    }

    @Transactional(readOnly = true)
    public Page<TransactionHistoryItem> getTransactions(
            String cardReference,
            CreditCardTransactionFilter filter,
            String email,
            Pageable pageable
    ) {
        CreditAccount creditAccount = findOwnedCreditCard(cardReference, email).getCreditAccount();

        Specification<LedgerEntry> spec =
                LedgerEntrySpecifications.belongsToAccount(List.of(creditAccount.getLedgerAccount().getId()))
                        .and(LedgerEntrySpecifications.hasTransactionType(filter.type()))
                        .and(LedgerEntrySpecifications.createdAfterOrEqual(filter.dateFrom()))
                        .and(LedgerEntrySpecifications.createdBefore(filter.dateTo()));

        Page<LedgerEntry> entries =
                ledgerEntryRepository.findAll(spec, TransactionHistorySortHelper.normalize(pageable));

        return transactionHistoryItemAssembler.toItems(entries, entry -> creditAccount.getAccountNumber());
    }

    @Transactional(readOnly = true)
    public Page<TransactionHistoryItem> getStatementLines(
            String cardReference,
            String statementReference,
            String email,
            Pageable pageable
    ) {
        CreditAccount creditAccount = findOwnedCreditCard(cardReference, email).getCreditAccount();

        CreditStatement statement = creditStatementRepository
                .findByStatementReferenceAndCreditAccount(statementReference, creditAccount)
                .orElseThrow(() -> new CreditStatementNotFoundException("Credit statement not found"));

        BankTransaction interestTransaction = statement.getInterestTransaction();

        Page<LedgerEntry> entries = ledgerEntryRepository.findStatementLines(
                creditAccount.getLedgerAccount(),
                statement.getPeriodStart().atStartOfDay(ZoneOffset.UTC).toInstant(),
                statement.getStatementDate().atStartOfDay(ZoneOffset.UTC).toInstant(),
                interestTransaction == null ? null : interestTransaction.getId(),
                TransactionHistorySortHelper.normalize(pageable)
        );

        return transactionHistoryItemAssembler.toItems(entries, entry -> creditAccount.getAccountNumber());
    }

    private CreditCard issueCard(CreditAccount creditAccount, CardSpendingLimits spendingLimits) {
        YearMonth currentYearMonth = YearMonth.now(clock);
        IssuedCard issuedCard = cardIssuer.issue(currentYearMonth);

        return creditCardRepository.save(CreditCard.createNew(
                referenceGenerator.generate(),
                issuedCard.lastFourDigits(),
                issuedCard.expirationYearMonth(),
                currentYearMonth,
                creditAccount,
                spendingLimits
        ));
    }

    private CreditCard findOwnedCreditCard(String cardReference, String email) {
        return creditCardRepository.findByCardReferenceAndCreditAccount_Customer_Email(cardReference, email)
                .orElseThrow(() -> new CreditCardNotFoundException("Credit card not found"));
    }
}
