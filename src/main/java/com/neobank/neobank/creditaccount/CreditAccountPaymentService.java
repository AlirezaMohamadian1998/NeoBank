package com.neobank.neobank.creditaccount;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentRequest;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentResponse;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyResultNotFoundException;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.FxInfo;
import com.neobank.neobank.transaction.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CreditAccountPaymentService {

    private final CreditAccountRepository creditAccountRepository;

    private final AccountRepository accountRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final LedgerPostingService ledgerPostingService;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final ReferenceGenerator referenceGenerator;

    private final FxRateService fxRateService;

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
    public CreditAccountRepaymentResponse repay(
            String accountNumber,
            CreditAccountRepaymentRequest request,
            String idempotencyKey,
            String customerEmail
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        CreditAccount creditAccount =
                creditAccountRepository.findByAccountNumberAndCustomer_Email(accountNumber, customerEmail)
                        .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));

        Account sourceAccount =
                accountRepository.findByAccountNumberAndCustomer_Email(request.sourceAccountNumber(), customerEmail)
                        .orElseThrow(AccountNotFoundException::new);

        boolean isCrossCurrency = sourceAccount.getCurrency() != creditAccount.getCurrency();

        if(!isCrossCurrency && request.lockId() != null) {
            throw new InvalidCreditAccountRepaymentException("Lock ID is not required for same currency repayment");
        }

        if(isCrossCurrency && request.lockId() == null) {
            throw new FxRateLockUnavailableException("Lock ID is required for cross-currency repayment");
        }

        String canonicalRequest = String.join(
                "|",
                TransactionType.CREDIT_CARD_REPAYMENT.name(),
                accountNumber,
                request.sourceAccountNumber(),
                request.amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                request.lockId() != null ? request.lockId() : ""
        );

        String requestHash = requestHasher.hashRequest(canonicalRequest);

        Optional<IdempotencyRecord> idempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(idempotencyRecord.isPresent()) {
            BankTransaction existingTransaction =
                    bankTransactionRepository.findByReference(idempotencyRecord.get().getResultReference())
                            .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            return CreditAccountMapper.toRepaymentResponse(
                    creditAccount,
                    sourceAccount,
                    existingTransaction,
                    existingTransaction.getEntry(EntryDirection.DEBIT),
                    existingTransaction.getEntry(EntryDirection.CREDIT)
            );
        }

        if(sourceAccount.getAccountType() != AccountType.CURRENT) {
            throw new InvalidCreditAccountRepaymentException("Credit accounts can only be repaid from a current account");
        }

        creditAccount.ensureOpen();
        creditAccount.ensureWithinOutstandingBalance(request.amount());

        BankTransaction savedTransaction = postRepayment(
                creditAccount,
                sourceAccount,
                request.amount(),
                request.lockId(),
                customerEmail
        );

        idempotencyService.save(
                IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        sourceAccount.getCustomer(),
                        savedTransaction.getReference()
                )
        );

        return CreditAccountMapper.toRepaymentResponse(
                creditAccount,
                sourceAccount,
                savedTransaction,
                savedTransaction.getEntry(EntryDirection.DEBIT),
                savedTransaction.getEntry(EntryDirection.CREDIT)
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
    public CreditAccountPayoutResponse payOut(
            String accountNumber,
            CreditAccountPayoutRequest request,
            String idempotencyKey,
            String customerEmail
    ) {
        IdempotencyService.requireValidKey(idempotencyKey);

        CreditAccount creditAccount =
                creditAccountRepository.findByAccountNumberAndCustomer_Email(accountNumber, customerEmail)
                        .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));

        Account destinationAccount =
                accountRepository.findByAccountNumberAndCustomer_Email(request.destinationAccountNumber(), customerEmail)
                        .orElseThrow(AccountNotFoundException::new);

        boolean isCrossCurrency = destinationAccount.getCurrency() != creditAccount.getCurrency();

        if(!isCrossCurrency && request.lockId() != null) {
            throw new InvalidCreditAccountPayoutException("Lock ID is not required for same currency payout");
        }

        if(isCrossCurrency && request.lockId() == null) {
            throw new FxRateLockUnavailableException("Lock ID is required for cross-currency payout");
        }

        String canonicalRequest = String.join(
                "|",
                TransactionType.CREDIT_CARD_PAYOUT.name(),
                accountNumber,
                request.destinationAccountNumber(),
                request.lockId() != null ? request.lockId() : ""
        );

        String requestHash = requestHasher.hashRequest(canonicalRequest);

        Optional<IdempotencyRecord> idempotencyRecord =
                idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(idempotencyRecord.isPresent()) {
            BankTransaction existingTransaction =
                    bankTransactionRepository.findByReference(idempotencyRecord.get().getResultReference())
                            .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            return CreditAccountMapper.toPayoutResponse(
                    creditAccount,
                    destinationAccount,
                    existingTransaction,
                    existingTransaction.getEntry(EntryDirection.DEBIT),
                    existingTransaction.getEntry(EntryDirection.CREDIT)
            );
        }

        if(destinationAccount.getAccountType() != AccountType.CURRENT) {
            throw new InvalidCreditAccountPayoutException("Credit balances can only be paid out to a current account");
        }

        creditAccount.ensureOpen();

        // held credit is kept back, so a later capture doesn't turn the paid-out credit into debt
        BigDecimal amount = creditAccount.getLedgerAccount().getBalance().negate()
                .subtract(creditAccount.getLedgerAccount().getHeldAmount());

        if(amount.signum() <= 0) {
            throw new NothingToPayOutException("There is no credit balance to pay out");
        }

        BankTransaction savedTransaction = postPayout(
                creditAccount,
                destinationAccount,
                amount,
                request.lockId(),
                customerEmail
        );

        idempotencyService.save(
                IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        destinationAccount.getCustomer(),
                        savedTransaction.getReference()
                )
        );

        return CreditAccountMapper.toPayoutResponse(
                creditAccount,
                destinationAccount,
                savedTransaction,
                savedTransaction.getEntry(EntryDirection.DEBIT),
                savedTransaction.getEntry(EntryDirection.CREDIT)
        );
    }

    public BankTransaction postRepayment(
            CreditAccount creditAccount,
            Account sourceAccount,
            BigDecimal amount,
            String lockId,
            String customerEmail
    ) {
        BankTransaction bankTransaction = BankTransaction.createNew(
                amount,
                creditAccount.getCurrency(),
                TransactionType.CREDIT_CARD_REPAYMENT,
                referenceGenerator.generate(),
                null
        );

        FxInfo fxInfo = null;

        if(sourceAccount.getCurrency() != creditAccount.getCurrency()) {
            fxInfo = fxRateService.getLockedFxInfo(
                    customerEmail,
                    lockId,
                    creditAccount.getCurrency(),
                    sourceAccount.getCurrency(),
                    creditAccount.getCurrency()
            );

            bankTransaction.addFxInfo(fxInfo);
        }

        ledgerPostingService.post(
                bankTransaction,
                sourceAccount.getLedgerAccount(),
                EntryDirection.DEBIT,
                fxInfo == null
                        ? amount.setScale(2, RoundingMode.HALF_EVEN)
                        : fxInfo.convert(amount, CurrencyContext.SOURCE)
        );

        ledgerPostingService.post(
                bankTransaction,
                creditAccount.getLedgerAccount(),
                EntryDirection.CREDIT,
                amount
        );

        if(fxInfo != null) {
            ledgerPostingService.postFxClearing(bankTransaction);
        }

        ledgerPostingService.complete(bankTransaction);

        return bankTransactionRepository.save(bankTransaction);
    }

    public BankTransaction postPayout(
            CreditAccount creditAccount,
            Account destinationAccount,
            BigDecimal amount,
            String lockId,
            String customerEmail
    ) {
        BankTransaction bankTransaction = BankTransaction.createNew(
                amount,
                creditAccount.getCurrency(),
                TransactionType.CREDIT_CARD_PAYOUT,
                referenceGenerator.generate(),
                null
        );

        FxInfo fxInfo = null;

        if(destinationAccount.getCurrency() != creditAccount.getCurrency()) {
            fxInfo = fxRateService.getLockedFxInfo(
                    customerEmail,
                    lockId,
                    creditAccount.getCurrency(),
                    creditAccount.getCurrency(),
                    destinationAccount.getCurrency()
            );

            bankTransaction.addFxInfo(fxInfo);
        }

        ledgerPostingService.post(
                bankTransaction,
                creditAccount.getLedgerAccount(),
                EntryDirection.DEBIT,
                amount
        );

        ledgerPostingService.post(
                bankTransaction,
                destinationAccount.getLedgerAccount(),
                EntryDirection.CREDIT,
                fxInfo == null
                        ? amount.setScale(2, RoundingMode.HALF_EVEN)
                        : fxInfo.convert(amount, CurrencyContext.DESTINATION)
        );

        if(fxInfo != null) {
            ledgerPostingService.postFxClearing(bankTransaction);
        }

        ledgerPostingService.complete(bankTransaction);

        return bankTransactionRepository.save(bankTransaction);
    }
}
