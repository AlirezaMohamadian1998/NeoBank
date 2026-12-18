package com.neobank.neobank.creditaccount;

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
import com.neobank.neobank.card.credit.CreditCard;
import com.neobank.neobank.card.credit.CreditCardRepository;
import com.neobank.neobank.card.credit.CreditCardService;
import com.neobank.neobank.card.credit.dto.CreditCardApplicationRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountTransactionFilter;
import com.neobank.neobank.creditaccount.dto.CreditLimitIncreaseRequest;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementNotFoundException;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.creditaccount.statement.dto.CreditStatementResponse;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.customer.CustomerNotFoundException;
import com.neobank.neobank.customer.CustomerRepository;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyResultNotFoundException;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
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
import org.springframework.data.domain.PageRequest;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CreditAccountService {

    private final CreditAccountRepository creditAccountRepository;

    private final CreditCardRepository creditCardRepository;

    private final CreditCardService creditCardService;

    private final CreditStatementRepository creditStatementRepository;

    private final CreditStatementService creditStatementService;

    private final LedgerEntryRepository ledgerEntryRepository;

    private final TransactionHistoryItemAssembler transactionHistoryItemAssembler;

    private final CustomerRepository customerRepository;

    private final CreditAccountProperties creditAccountProperties;

    private final AccountNumberGenerator accountNumberGenerator;

    private final ApplicationRepository applicationRepository;

    private final ApplicationProperties applicationProperties;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final ReferenceGenerator referenceGenerator;

    private final AuditLogService auditLogService;

    private final Clock clock;

    @Transactional(readOnly = true)
    public Page<CreditAccountResponse> getCreditAccounts(String email, Pageable pageable) {
        // The query orders newest first itself, so a client's sort is dropped
        Page<CreditAccount> creditAccounts = creditAccountRepository.findAllByCustomer_EmailOrderByCreatedAtDescIdDesc(
                email,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())
        );

        Map<Long, List<CreditCard>> cardsByAccountId = creditAccounts.isEmpty()
                ? Map.of()
                : creditCardRepository.findAllByCreditAccountInOrderByCreatedAtDescIdDesc(creditAccounts.getContent())
                        .stream()
                        .collect(Collectors.groupingBy(card -> card.getCreditAccount().getId()));

        return creditAccounts.map(creditAccount -> CreditAccountMapper.toResponse(
                creditAccount,
                cardsByAccountId.getOrDefault(creditAccount.getId(), List.of())
        ));
    }

    @Transactional(readOnly = true)
    public CreditAccountResponse getCreditAccount(String accountNumber, String email) {
        CreditAccount creditAccount = findOwnedCreditAccount(accountNumber, email);
        List<CreditCard> cards = creditCardRepository.findAllByCreditAccountOrderByCreatedAtDescIdDesc(creditAccount);

        return CreditAccountMapper.toResponse(creditAccount, cards);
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
    public CreditAccountResponse lowerCreditLimit(String accountNumber, String email, BigDecimal creditLimit) {
        CreditAccount creditAccount = creditAccountRepository.findAndLockByAccountNumberAndCustomer_Email(accountNumber, email)
                .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));

        BigDecimal oldCreditLimit = creditAccount.getCreditLimit();
        creditAccount.lowerCreditLimit(creditLimit);
        auditLogService.recordChange(
                email,
                AuditEventType.CREDIT_LIMIT_CHANGED,
                AuditTargetType.CREDIT_ACCOUNT,
                accountNumber,
                oldCreditLimit,
                creditAccount.getCreditLimit()
        );

        List<CreditCard> cards = creditCardRepository.findAllByCreditAccountOrderByCreatedAtDescIdDesc(creditAccount);

        return CreditAccountMapper.toResponse(creditAccount, cards);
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
    public ApplicationResponse submitCreditCardApplication(CreditCardApplicationRequest request, String email, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel Application's committed row is visible to the pending check below.
        Customer customer = customerRepository.findAndLockByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        Instant now = Instant.now(clock);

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

        CreditCard creditCard = creditCardService.issueCard(creditAccount);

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
    public ApplicationResponse submitCreditLimitIncrease(
            String accountNumber,
            CreditLimitIncreaseRequest request,
            String email,
            String idempotencyKey
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel increase's committed row is visible to the pending check below
        CreditAccount creditAccount = creditAccountRepository.findAndLockByAccountNumberAndCustomer_Email(accountNumber, email)
                .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));

        Instant now = Instant.now(clock);

        String requestHash = requestHasher.hashRequest(String.join(
                "|",
                "SUBMIT_CREDIT_LIMIT_INCREASE",
                accountNumber,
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
    public Page<TransactionHistoryItem> getTransactions(
            String accountNumber,
            CreditAccountTransactionFilter filter,
            String email,
            Pageable pageable
    ) {
        CreditAccount creditAccount = findOwnedCreditAccount(accountNumber, email);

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
    public Page<CreditStatementResponse> getStatements(String accountNumber, String email, Pageable pageable) {
        CreditAccount creditAccount = findOwnedCreditAccount(accountNumber, email);

        LocalDate today = LocalDate.now(clock);

        return creditStatementRepository.findByCreditAccountOrderByStatementDateDesc(creditAccount, pageable)
                .map(statement -> CreditAccountMapper.toStatementResponse(
                        statement,
                        creditStatementService.getPaymentsTowardStatement(statement),
                        today
                ));
    }

    @Transactional(readOnly = true)
    public CreditStatementResponse getStatement(String statementReference, String email) {
        return creditStatementRepository.findByStatementReferenceAndCreditAccount_Customer_Email(statementReference, email)
                .map(statement -> CreditAccountMapper.toStatementResponse(
                        statement,
                        creditStatementService.getPaymentsTowardStatement(statement),
                        LocalDate.now(clock)
                ))
                .orElseThrow(() -> new CreditStatementNotFoundException("Credit statement not found"));
    }

    @Transactional(readOnly = true)
    public Page<TransactionHistoryItem> getStatementLines(
            String statementReference,
            String email,
            Pageable pageable
    ) {
        CreditStatement statement = creditStatementRepository
                .findByStatementReferenceAndCreditAccount_Customer_Email(statementReference, email)
                .orElseThrow(() -> new CreditStatementNotFoundException("Credit statement not found"));

        CreditAccount creditAccount = statement.getCreditAccount();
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

    private CreditAccount findOwnedCreditAccount(String accountNumber, String email) {
        return creditAccountRepository.findByAccountNumberAndCustomer_Email(accountNumber, email)
                .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));
    }

    private Optional<ApplicationResponse> findReplayedApplication(String idempotencyKey, String email, String requestHash, Instant now) {
        return idempotencyService.findAndValidateRecord(idempotencyKey, email, requestHash)
                .map(record -> applicationRepository.findByApplicationReferenceAndCustomer_Email(record.getResultReference(), email)
                        .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found")))
                .map(application -> ApplicationMapper.toResponse(application, now));
    }
}
