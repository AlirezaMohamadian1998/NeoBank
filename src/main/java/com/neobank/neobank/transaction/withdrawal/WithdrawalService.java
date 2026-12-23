package com.neobank.neobank.transaction.withdrawal;

import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.idempotency.*;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerAccountRepository;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class WithdrawalService {

    private final BankTransactionRepository bankTransactionRepository;

    private final AccountRepository accountRepository;

    private final LedgerAccountRepository ledgerAccountRepository;

    private final ReferenceGenerator referenceGenerator;

    private final LedgerPostingService ledgerPostingService;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final InternalAccountRepository internalAccountRepository;

    private final FxRateService fxRateService;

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
    public WithdrawalResponse withdraw(WithdrawalRequest request, String accountNumber, String customerEmail, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        ledgerAccountRepository.findAndLockByAccountNumberAndCustomerEmail(accountNumber, customerEmail);

        var account = accountRepository.findByAccountNumberAndCustomer_Email(accountNumber, customerEmail)
                .orElseThrow(AccountNotFoundException::new);

        boolean isCrossCurrency = account.getCurrency() != request.requestedCurrency();

        if(!isCrossCurrency && request.lockId() != null) {
            throw new InvalidWithdrawalException("Lock ID is not required for same currency operation.");
        }

        if(isCrossCurrency && request.lockId() == null) {
            throw new FxRateLockUnavailableException("Lock ID is required for cross-currency operation.");
        }

        String normalizedNote = "";
        if(request.note() != null) {
            normalizedNote = request.note().trim();
        }

        String canonicalRequest = String.join(
                "|",
                TransactionType.WITHDRAWAL.name(),
                accountNumber,
                request.amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                request.requestedCurrency().name(),
                account.getCurrency().name(),
                request.lockId() != null ? request.lockId() : "",
                normalizedNote
        );

        String requestHash = requestHasher.hashRequest(canonicalRequest);

        var existingIdempotencyRecord = idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash);

        if(existingIdempotencyRecord.isPresent()) {
            var existingTransaction = bankTransactionRepository.findByReference(existingIdempotencyRecord.get().getResultReference())
                    .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            var existingEntry = existingTransaction
                    .getEntries()
                    .stream()
                    .filter(entry -> entry.getDirection() == EntryDirection.DEBIT)
                    .filter(entry ->
                            entry.getLedgerAccount().getId()
                                    .equals(account.getLedgerAccount().getId()))
                    .findFirst().
                    orElseThrow();

            return WithdrawalMapper.toResponse(existingTransaction, existingEntry, accountNumber);
        }

        var ledgerAccount = account.getLedgerAccount();

        var settlementAccount = internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, request.requestedCurrency())
                .orElseThrow(() -> new IllegalStateException("Settlement account is not configured for " + request.requestedCurrency()));

        var bankTransaction = BankTransaction.createNew(
                request.amount(),
                request.requestedCurrency(),
                TransactionType.WITHDRAWAL,
                referenceGenerator.generate(),
                request.note()
        );

        FxInfo fxInfo = null;

        if(isCrossCurrency) {
            fxInfo = fxRateService.getLockedFxInfo(
                    customerEmail,
                    request.lockId(),
                    request.requestedCurrency(),
                    account.getCurrency(),
                    request.requestedCurrency()
            );

            bankTransaction.addFxInfo(fxInfo);
        }

        var ledgerEntry = ledgerPostingService.post(
                bankTransaction,
                ledgerAccount,
                EntryDirection.DEBIT,
                fxInfo == null
                        ? request.amount().setScale(2, RoundingMode.HALF_EVEN)
                        : fxInfo.convert(request.amount(), CurrencyContext.SOURCE)
        );

        ledgerPostingService.postInternal(
                bankTransaction,
                settlementAccount,
                EntryDirection.CREDIT,
                request.amount()
        );

        if(isCrossCurrency) {
            ledgerPostingService.postFxClearing(bankTransaction);
        }

        ledgerPostingService.complete(bankTransaction);
        var savedTransaction = bankTransactionRepository.save(bankTransaction);

        idempotencyService.save(IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        account.getCustomer(),
                        savedTransaction.getReference()
                )
        );

        return WithdrawalMapper.toResponse(savedTransaction, ledgerEntry, accountNumber);
    }
}
