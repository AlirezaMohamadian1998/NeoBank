package com.neobank.neobank.account;

import com.neobank.neobank.account.dto.AccountClosingRequest;
import com.neobank.neobank.account.dto.AccountClosingResponse;
import com.neobank.neobank.application.ApplicationRepository;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.audit.AuditTargetType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.debit.DebitCardRepository;
import com.neobank.neobank.card.payment.CardAuthorizationRepository;
import com.neobank.neobank.card.payment.CardAuthorizationStatus;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.idempotency.*;
import com.neobank.neobank.ledger.AccountClosedException;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.loan.LoanStatus;
import com.neobank.neobank.savings.SavingsInterestService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AccountClosingService {

    private final AccountRepository accountRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final DebitCardRepository debitCardRepository;

    private final CardAuthorizationRepository cardAuthorizationRepository;

    private final LoanRepository loanRepository;

    private final ApplicationRepository applicationRepository;

    private final SavingsInterestService savingsInterestService;

    private final LedgerPostingService ledgerPostingService;

    private final FxRateService fxRateService;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final ReferenceGenerator referenceGenerator;

    private final Clock clock;

    private final AuditLogService auditLogService;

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
    public AccountClosingResponse close(
            String accountNumber,
            AccountClosingRequest request,
            String idempotencyKey,
            String customerEmail
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        if(accountNumber.equals(request.payoutAccountNumber())) {
            throw new InvalidAccountClosingException("An account cannot be paid out to itself");
        }

        Long accountId = accountRepository.findIdByAccountNumberAndCustomerEmail(accountNumber, customerEmail)
                .orElseThrow(AccountNotFoundException::new);

        Long payoutAccountId = accountRepository.findIdByAccountNumberAndCustomerEmail(request.payoutAccountNumber(), customerEmail)
                .orElseThrow(() -> new AccountNotFoundException("Payout account not found"));

        // both accounts are locked in id order, so two closings paying out to each other can't deadlock
        Account firstLocked = accountRepository.findAndLockById(Math.min(accountId, payoutAccountId)).orElseThrow();
        Account secondLocked = accountRepository.findAndLockById(Math.max(accountId, payoutAccountId)).orElseThrow();

        Account account = firstLocked.getId().equals(accountId) ? firstLocked : secondLocked;
        Account payoutAccount = account == firstLocked ? secondLocked : firstLocked;

        String canonicalRequest = String.join(
                "|",
                "ACCOUNT_CLOSING",
                accountNumber,
                request.payoutAccountNumber(),
                request.lockId() != null ? request.lockId() : ""
        );

        String requestHash = requestHasher.hashRequest(canonicalRequest);

        Optional<IdempotencyRecord> idempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(idempotencyRecord.isPresent()) {
            String resultReference = idempotencyRecord.get().getResultReference();

            // the result is the payout transaction, or the account's own ledger reference when nothing was paid out
            BankTransaction payout = resultReference.equals(account.getLedgerAccount().getLedgerReference())
                    ? null
                    : bankTransactionRepository.findByReference(resultReference)
                            .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            return AccountMapper.toClosingResponse(account, payout);
        }

        account.getLedgerAccount().ensureCanDebit();

        if(payoutAccount.getStatus() == LedgerAccountStatus.CLOSED) {
            throw new AccountClosedException("Payout account is closed");
        }

        if(account.getLedgerAccount().getHeldAmount().signum() != 0) {
            throw new AccountNotClosableException("Account has card payments on hold");
        }

        Instant now = Instant.now(clock);

        if(cardAuthorizationRepository.existsByMerchantLedgerAccountAndStatusAndExpiresAtAfter(
                account.getLedgerAccount(), CardAuthorizationStatus.AUTHORIZED, now)) {
            throw new AccountNotClosableException("Account has card payments waiting for capture");
        }

        // a locking read sees a loan moved to this account while the closing waited for its lock; a plain read uses an older snapshot
        if(loanRepository.findAllForShareByRepaymentAccount(account).stream().anyMatch(loan -> loan.getStatus() == LoanStatus.ACTIVE)) {
            throw new AccountNotClosableException("Account repays an active loan; change the loan's repayment account first");
        }

        List<String> pendingApplications = applicationRepository.findPendingLoanApplicationReferences(account, now);

        if(!pendingApplications.isEmpty()) {
            throw new AccountNotClosableException(
                    "Account is used by pending Applications " + String.join(", ", pendingApplications) + "; cancel them first"
            );
        }

        if(account.getAccountType() == AccountType.SAVINGS) {
            savingsInterestService.payInterestEarnedUpTo(account, LocalDate.now(clock));
        }

        BigDecimal payoutAmount = account.getBalance();
        boolean needsLock = payoutAmount.signum() > 0 && account.getCurrency() != payoutAccount.getCurrency();

        if(!needsLock && request.lockId() != null) {
            throw new InvalidAccountClosingException("Lock ID is not required when nothing is converted");
        }

        if(needsLock && request.lockId() == null) {
            throw new FxRateLockUnavailableException("Lock ID is required for a payout in another currency");
        }

        BankTransaction payout = payoutAmount.signum() > 0
                ? postPayout(account, payoutAccount, payoutAmount, request.lockId(), customerEmail)
                : null;

        debitCardRepository.findAllByFundingAccount(account).stream()
                .filter(debitCard -> debitCard.getStatus() != CardStatus.CLOSED)
                .forEach(DebitCard::closeCard);

        account.close(payoutAccount);
        auditLogService.record(customerEmail, AuditEventType.ACCOUNT_CLOSED, AuditTargetType.ACCOUNT, accountNumber);

        // updatedAt is set on flush, and closedAt is read from it
        accountRepository.flush();

        idempotencyService.save(
                IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        account.getCustomer(),
                        payout != null ? payout.getReference() : account.getLedgerAccount().getLedgerReference()
                )
        );

        return AccountMapper.toClosingResponse(account, payout);
    }

    private BankTransaction postPayout(
            Account account,
            Account payoutAccount,
            BigDecimal amount,
            String lockId,
            String customerEmail
    ) {
        BankTransaction payout = BankTransaction.createNew(
                amount,
                account.getCurrency(),
                TransactionType.ACCOUNT_CLOSING_PAYOUT,
                referenceGenerator.generate(),
                null
        );

        FxInfo fxInfo = null;

        if(lockId != null) {
            fxInfo = fxRateService.getLockedFxInfo(
                    customerEmail,
                    lockId,
                    account.getCurrency(),
                    account.getCurrency(),
                    payoutAccount.getCurrency()
            );

            payout.addFxInfo(fxInfo);
        }

        BigDecimal creditedAmount = amount.multiply(fxInfo == null ? BigDecimal.ONE : fxInfo.getRate(CurrencyContext.DESTINATION))
                .setScale(2, RoundingMode.HALF_EVEN);

        if(creditedAmount.signum() == 0) {
            throw new InvalidAccountClosingException("The balance is too small to convert into the payout account's currency");
        }

        ledgerPostingService.post(payout, account.getLedgerAccount(), EntryDirection.DEBIT, amount);
        ledgerPostingService.post(payout, payoutAccount.getLedgerAccount(), EntryDirection.CREDIT, creditedAmount);

        if(fxInfo != null) {
            ledgerPostingService.postFxClearing(payout);
        }

        payout.complete();

        return bankTransactionRepository.save(payout);
    }
}
