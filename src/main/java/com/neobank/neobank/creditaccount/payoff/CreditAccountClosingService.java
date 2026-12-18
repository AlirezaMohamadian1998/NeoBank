package com.neobank.neobank.creditaccount.payoff;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.application.ApplicationRepository;
import com.neobank.neobank.application.CreditLimitIncrease;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.credit.CreditCard;
import com.neobank.neobank.card.credit.CreditCardRepository;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountMapper;
import com.neobank.neobank.creditaccount.CreditAccountNotFoundException;
import com.neobank.neobank.creditaccount.CreditAccountPaymentService;
import com.neobank.neobank.creditaccount.CreditAccountRepository;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingRequest;
import com.neobank.neobank.creditaccount.payoff.dto.CreditAccountClosingResponse;
import com.neobank.neobank.creditaccount.payoff.dto.PayoffQuoteResponse;
import com.neobank.neobank.creditaccount.statement.CreditStatement;
import com.neobank.neobank.creditaccount.statement.CreditStatementRepository;
import com.neobank.neobank.creditaccount.statement.CreditStatementService;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyResultNotFoundException;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.ledger.LedgerAccount;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CreditAccountClosingService {

    private final CreditAccountRepository creditAccountRepository;

    private final CreditCardRepository creditCardRepository;

    private final CreditStatementRepository creditStatementRepository;

    private final AccountRepository accountRepository;

    private final CreditStatementService creditStatementService;

    private final CreditAccountPaymentService creditAccountPaymentService;

    private final PayoffQuoteCache payoffQuoteCache;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final Clock clock;

    private final ApplicationRepository applicationRepository;

    private final AuditLogService auditLogService;

    @Transactional
    @Retryable(
            delay = 200,
            maxDelay = 4000,
            maxRetries = 4,
            multiplier = 2,
            jitter = 50,
            includes = ConcurrencyFailureException.class
    )
    public PayoffQuoteResponse quotePayoff(String accountNumber, String customerEmail) {
        CreditAccount creditAccount =
                creditAccountRepository.findAndLockByAccountNumberAndCustomer_Email(accountNumber, customerEmail)
                        .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));

        creditAccount.ensureOpen();
        creditAccount.ensureNothingOnHold();

        LocalDate today = LocalDate.now(clock);

        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), today);
        creditAccountRepository.flush();

        LedgerAccount accountLedger = creditAccount.getLedgerAccount();

        BigDecimal accruedInterest = creditStatementService.calculatePayoffInterest(creditAccount, today);
        BigDecimal payoffAmount = accountLedger.getBalance().add(accruedInterest);

        PayoffQuote quote = new PayoffQuote(
                UUID.randomUUID().toString(),
                accountNumber,
                payoffAmount,
                today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        payoffQuoteCache.put(customerEmail, quote);

        return new PayoffQuoteResponse(
                quote.quoteId(),
                accountNumber,
                creditAccount.getCurrency(),
                accountLedger.getBalance(),
                accruedInterest,
                payoffAmount,
                quote.expiresAt()
        );
    }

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
    public CreditAccountClosingResponse close(
            String accountNumber,
            CreditAccountClosingRequest request,
            String idempotencyKey,
            String customerEmail
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        CreditAccount creditAccount =
                creditAccountRepository.findAndLockByAccountNumberAndCustomer_Email(accountNumber, customerEmail)
                        .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));

        Account payoffAccount =
                accountRepository.findByAccountNumberAndCustomer_Email(request.payoffAccountNumber(), customerEmail)
                        .orElseThrow(AccountNotFoundException::new);

        boolean isCrossCurrency = payoffAccount.getCurrency() != creditAccount.getCurrency();

        if(!isCrossCurrency && request.lockId() != null) {
            throw new InvalidCreditAccountClosingException("Lock ID is not required for same currency closing");
        }

        if(isCrossCurrency && request.lockId() == null) {
            throw new FxRateLockUnavailableException("Lock ID is required for cross-currency closing");
        }

        String canonicalRequest = String.join(
                "|",
                "CREDIT_ACCOUNT_CLOSING",
                accountNumber,
                request.quoteId(),
                request.payoffAccountNumber(),
                request.lockId() != null ? request.lockId() : ""
        );

        String requestHash = requestHasher.hashRequest(canonicalRequest);

        Optional<IdempotencyRecord> idempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(idempotencyRecord.isPresent()) {
            CreditStatement closingStatement = creditStatementRepository
                    .findByStatementReferenceAndCreditAccount(idempotencyRecord.get().getResultReference(), creditAccount)
                    .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            return CreditAccountMapper.toClosingResponse(creditAccount, creditAccount.getPayoffAccount(), closingStatement);
        }

        if(payoffAccount.getAccountType() != AccountType.CURRENT) {
            throw new InvalidCreditAccountClosingException("Credit accounts can only be paid off and closed with a current account");
        }

        creditAccount.ensureOpen();
        creditAccount.ensureNothingOnHold();

        Instant now = Instant.now(clock);

        for(CreditLimitIncrease increase : applicationRepository.findPendingCreditLimitIncreases(creditAccount, now)) {
            increase.cancel(now);
            auditLogService.record(customerEmail, AuditEventType.APPLICATION_CANCELLED, AuditTargetType.APPLICATION, increase.getApplicationReference());
        }

        LocalDate today = LocalDate.now(clock);

        creditStatementService.closeCyclesAndChargeLateFeesUpTo(creditAccount.getId(), today);
        creditAccountRepository.flush();

        LedgerAccount accountLedger = creditAccount.getLedgerAccount();

        PayoffQuote quote = payoffQuoteCache.get(customerEmail, accountNumber, request.quoteId())
                .filter(cachedQuote -> Instant.now(clock).isBefore(cachedQuote.expiresAt()))
                .orElseThrow(() -> new PayoffQuoteExpiredException("Payoff quote not found or expired"));

        CreditStatement closingStatement = creditStatementService.writeClosingStatement(creditAccount, today);

        BigDecimal payoffAmount = accountLedger.getBalance();

        // Only the amount is compared: a change that leaves it as quoted, such as a new credit limit, keeps the quote good
        if(payoffAmount.compareTo(quote.payoffAmount()) != 0) {
            throw new PayoffQuoteExpiredException("The payoff amount changed after the quote was made");
        }

        if(payoffAmount.signum() > 0) {
            creditAccountPaymentService.postRepayment(creditAccount, payoffAccount, payoffAmount, request.lockId(), customerEmail);
        } else if(payoffAmount.signum() < 0) {
            creditAccountPaymentService.postPayout(creditAccount, payoffAccount, payoffAmount.negate(), request.lockId(), customerEmail);
        }

        creditCardRepository.findAllByCreditAccountOrderByCreatedAtDescIdDesc(creditAccount).stream()
                .filter(card -> card.getStatus() != CardStatus.CLOSED)
                .forEach(CreditCard::closeCard);

        creditAccount.close(payoffAccount, now);
        auditLogService.record(customerEmail, AuditEventType.CREDIT_ACCOUNT_CLOSED, AuditTargetType.CREDIT_ACCOUNT, accountNumber);

        idempotencyService.save(
                IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        payoffAccount.getCustomer(),
                        closingStatement.getStatementReference()
                )
        );

        return CreditAccountMapper.toClosingResponse(creditAccount, payoffAccount, closingStatement);
    }
}
