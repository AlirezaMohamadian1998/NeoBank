package com.neobank.neobank.card.credit;

import com.neobank.neobank.account.AccountNumberGenerator;
import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.application.ApplicationAlreadyPendingException;
import com.neobank.neobank.application.ApplicationMapper;
import com.neobank.neobank.application.ApplicationProperties;
import com.neobank.neobank.application.ApplicationRepository;
import com.neobank.neobank.application.CreditCardApplication;
import com.neobank.neobank.application.CreditLimitIncrease;
import com.neobank.neobank.application.InvalidApplicationApprovalException;
import com.neobank.neobank.application.dto.ApplicationResponse;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.credit.dto.CreditCardApplicationRequest;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTermsResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTransactionFilter;
import com.neobank.neobank.card.credit.dto.CreditLimitIncreaseRequest;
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
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.idempotency.*;
import com.neobank.neobank.shared.money.CurrencyCode;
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
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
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

    private final CustomerRepository customerRepository;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final ReferenceGenerator referenceGenerator;

    private final AccountNumberGenerator accountNumberGenerator;

    private final CardIssuer cardIssuer;

    private final CardLimitProperties cardLimitProperties;

    private final CreditAccountProperties creditAccountProperties;

    private final CardDailySpendService cardDailySpendService;

    private final Clock clock;

    private final AuditLogService auditLogService;

    private final ApplicationRepository applicationRepository;

    private final ApplicationProperties applicationProperties;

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
    public ApplicationResponse submitCreditCardApplication(CreditCardApplicationRequest request, String email, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel Application's committed row is visible to the pending check below.
        Customer customer = customerRepository.findAndLockByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        Instant now = clock.instant();

        String requestHash = requestHasher.hashRequest(String.join(
                "|",
                "SUBMIT_CREDIT_CARD_APPLICATION",
                request.currency().name()
        ));

        Optional<ApplicationResponse> replay = findReplayedApplication(idempotencyKey, email, requestHash, now);

        if(replay.isPresent()) {
            return replay.get();
        }

        if(applicationRepository.hasPendingApplication(customer, CreditCardApplication.class, now)) {
            throw new ApplicationAlreadyPendingException("A Credit Card Application is already pending");
        }

        CreditCardApplication application = applicationRepository.save(CreditCardApplication.createNew(
                referenceGenerator.generate(),
                customer,
                request.currency(),
                creditAccountProperties.getDefaultAnnualInterestRate(request.currency()),
                now,
                applicationProperties.validity()
        ));

        idempotencyService.save(IdempotencyRecord.createNew(idempotencyKey, requestHash, customer, application.getApplicationReference()));

        auditLogService.record(
                customer.getEmail(),
                AuditEventType.APPLICATION_SUBMITTED,
                AuditTargetType.APPLICATION,
                application.getApplicationReference()
        );

        return ApplicationMapper.toResponse(application, now);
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
    public ApplicationResponse submitCreditLimitIncrease(
            String cardReference,
            CreditLimitIncreaseRequest request,
            String email,
            String idempotencyKey
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel increase's committed row is visible to the pending check below
        CreditAccount creditAccount = creditAccountRepository.findAndLockByCardReferenceAndCustomerEmail(cardReference, email)
                .orElseThrow(() -> new CreditCardNotFoundException("Credit card not found"));

        Instant now = clock.instant();

        String requestHash = requestHasher.hashRequest(String.join(
                "|",
                "SUBMIT_CREDIT_LIMIT_INCREASE",
                cardReference,
                request.requestedCreditLimit().setScale(2, RoundingMode.UNNECESSARY).toPlainString()
        ));

        Optional<ApplicationResponse> replay = findReplayedApplication(idempotencyKey, email, requestHash, now);

        if(replay.isPresent()) {
            return replay.get();
        }

        if(!applicationRepository.findPendingCreditLimitIncreases(creditAccount, now).isEmpty()) {
            throw new ApplicationAlreadyPendingException("A Credit Limit Increase is already pending for this credit account");
        }

        creditAccount.ensureOpen();

        if(request.requestedCreditLimit().compareTo(creditAccount.getCreditLimit()) <= 0) {
            throw new InvalidCreditLimitIncreaseException(
                    "Requested credit limit must be above the current limit of " + creditAccount.getCreditLimit().toPlainString()
            );
        }

        CreditLimitIncrease application = applicationRepository.save(CreditLimitIncrease.createNew(
                referenceGenerator.generate(),
                creditAccount,
                request.requestedCreditLimit(),
                now,
                applicationProperties.validity()
        ));

        Customer customer = creditAccount.getCustomer();

        idempotencyService.save(IdempotencyRecord.createNew(idempotencyKey, requestHash, customer, application.getApplicationReference()));

        auditLogService.record(
                customer.getEmail(),
                AuditEventType.APPLICATION_SUBMITTED,
                AuditTargetType.APPLICATION,
                application.getApplicationReference()
        );

        return ApplicationMapper.toResponse(application, now);
    }

    @Transactional
    public void approveCreditCardApplication(CreditCardApplication application, Admin admin, BigDecimal creditLimit, Instant now) {
        CurrencyCode currency = application.getCurrency();
        LocalDate today = LocalDate.ofInstant(now, clock.getZone());

        CreditAccount creditAccount = creditAccountRepository.save(CreditAccount.createNew(
                accountNumberGenerator.generateUnique(),
                referenceGenerator.generate(),
                application.getCustomer(),
                currency,
                creditLimit,
                application.getAnnualInterestRate(),
                today
        ));

        YearMonth currentYearMonth = YearMonth.from(today);
        IssuedCard issuedCard = cardIssuer.issue(currentYearMonth);

        CreditCard creditCard = creditCardRepository.save(CreditCard.createNew(
                referenceGenerator.generate(),
                issuedCard.lastFourDigits(),
                issuedCard.expirationYearMonth(),
                currentYearMonth,
                creditAccount,
                cardLimitProperties.getDefaultLimits(currency)
        ));

        application.approve(admin, creditCard, now);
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

        YearMonth currentYearMonth = YearMonth.now(clock);
        IssuedCard issuedCard = cardIssuer.issue(currentYearMonth);
        CardSpendingLimits spendingLimits = oldCard.getSpendingLimits();

        CreditCard replacement = creditCardRepository.save(CreditCard.createNew(
                referenceGenerator.generate(),
                issuedCard.lastFourDigits(),
                issuedCard.expirationYearMonth(),
                currentYearMonth,
                creditAccount,
                CardSpendingLimits.createNew(spendingLimits.getPerTransactionLimit(), spendingLimits.getDailyLimit())
        ));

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

    @Transactional
    public void approveCreditLimitIncrease(CreditLimitIncrease application, Admin admin, BigDecimal creditLimit, Instant now) {
        CreditAccount creditAccount = creditAccountRepository.findAndLockById(application.getCreditAccount().getId()).orElseThrow();

        if(creditLimit.compareTo(creditAccount.getCreditLimit()) <= 0) {
            throw new InvalidApplicationApprovalException(
                    "The credit limit must be above the current limit of " + creditAccount.getCreditLimit().toPlainString()
            );
        }

        if(creditLimit.compareTo(application.getRequestedCreditLimit()) > 0) {
            throw new InvalidApplicationApprovalException(
                    "The credit limit can't be above the requested limit of " + application.getRequestedCreditLimit().toPlainString()
            );
        }

        creditAccount.changeCreditLimit(creditLimit);
        application.approve(admin, creditLimit, now);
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

    // The new limit changes the ledger row, so a card payment checked against the old limit fails its version check and is retried
    @Transactional
    @Retryable(
            maxRetries = 4,
            delay = 200,
            multiplier = 2,
            maxDelay = 4000,
            jitter = 50,
            includes = ConcurrencyFailureException.class
    )
    public CreditCardRetrieveResponse lowerCreditLimit(String cardReference, String email, BigDecimal creditLimit) {
        CreditAccount creditAccount = creditAccountRepository.findAndLockByCardReferenceAndCustomerEmail(cardReference, email)
                .orElseThrow(() -> new CreditCardNotFoundException("Credit card not found"));

        BigDecimal oldCreditLimit = creditAccount.getCreditLimit();
        creditAccount.lowerCreditLimit(creditLimit);
        auditLogService.recordChange(email, AuditEventType.CREDIT_LIMIT_CHANGED, AuditTargetType.CREDIT_CARD, cardReference,
                oldCreditLimit, creditAccount.getCreditLimit());

        return getCreditCard(cardReference, email);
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

    private CreditCard findOwnedCreditCard(String cardReference, String email) {
        return creditCardRepository.findByCardReferenceAndCreditAccount_Customer_Email(cardReference, email)
                .orElseThrow(() -> new CreditCardNotFoundException("Credit card not found"));
    }

    private Optional<ApplicationResponse> findReplayedApplication(String idempotencyKey, String email, String requestHash, Instant now) {
        return idempotencyService.findAndValidateRecord(idempotencyKey, email, requestHash)
                .map(record -> applicationRepository.findByApplicationReferenceAndCustomer_Email(record.getResultReference(), email)
                        .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found")))
                .map(application -> ApplicationMapper.toResponse(application, now));
    }
}
