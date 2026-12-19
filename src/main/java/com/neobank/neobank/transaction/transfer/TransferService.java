package com.neobank.neobank.transaction.transfer;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxRateLockUnavailableException;
import com.neobank.neobank.fx.FxRateService;
import com.neobank.neobank.idempotency.*;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.*;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class TransferService {

    private final BankTransactionRepository bankTransactionRepository;

    private final ReferenceGenerator referenceGenerator;

    private final AccountRepository accountRepository;

    private final LedgerPostingService ledgerPostingService;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final FxRateService fxRateService;

    private final OutboxService outboxService;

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
    public TransferResponse transfer(TransferRequest request, String sourceAccountNumber, String senderEmail, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        Account sourceAccount = accountRepository.findByAccountNumberAndCustomer_Email(sourceAccountNumber, senderEmail)
                .orElseThrow(AccountNotFoundException::new);

        if(sourceAccountNumber.equals(request.destinationAccountNumber())) {
            throw new InvalidTransferException("Source and destination accounts cannot be the same");
        }

        Account destinationAccount = accountRepository.findByAccountNumber(request.destinationAccountNumber())
                .orElseThrow(() -> new AccountNotFoundException("Destination account not found"));

        boolean isCrossCurrency = (sourceAccount.getCurrency() != destinationAccount.getCurrency()) || (sourceAccount.getCurrency() != request.currency());

        if(!isCrossCurrency && request.lockId() != null) {
            throw new InvalidTransferException("Lock ID is not required for same currency operation.");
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
                TransactionType.TRANSFER.name(),
                sourceAccountNumber,
                destinationAccount.getAccountNumber(),
                request.amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                request.currency().name(),
                sourceAccount.getCurrency().name(),
                destinationAccount.getCurrency().name(),
                request.lockId() != null ? request.lockId() : "",
                normalizedNote
        );

        String requestHash = requestHasher.hashRequest(canonicalRequest);

        var existingIdempotencyRecord = idempotencyService.findAndValidateRecord(idempotencyKey, senderEmail, requestHash);

        if(existingIdempotencyRecord.isPresent()) {
            var existingTransaction = bankTransactionRepository.findByReference(existingIdempotencyRecord.get().getResultReference())
                    .orElseThrow(() -> new IdempotencyResultNotFoundException("Idempotency result not found"));

            var existingSourceEntry = existingTransaction
                    .getEntries()
                    .stream()
                    .filter(entry -> entry.getDirection() == EntryDirection.DEBIT)
                    .filter(entry ->
                            entry.getLedgerAccount().getId()
                                    .equals(sourceAccount.getLedgerAccount().getId()))
                    .findFirst()
                    .orElseThrow();

            return TransferMapper.toResponse(existingTransaction, existingSourceEntry, sourceAccountNumber, destinationAccount.getAccountNumber());
        }

        BankTransaction bankTransaction = BankTransaction.createNew(
                request.amount(),
                request.currency(),
                TransactionType.TRANSFER,
                referenceGenerator.generate(),
                request.note()
        );

        FxInfo fxInfo = null;

        if(isCrossCurrency) {
            fxInfo = fxRateService.getLockedFxInfo(
                    senderEmail,
                    request.lockId(),
                    request.currency(),
                    sourceAccount.getCurrency(),
                    destinationAccount.getCurrency()
            );

            bankTransaction.addFxInfo(fxInfo);
        }

        var sourceLedgerEntry = ledgerPostingService.post(
                bankTransaction,
                sourceAccount.getLedgerAccount(),
                EntryDirection.DEBIT,
                fxInfo == null
                        ? request.amount().setScale(2, RoundingMode.HALF_EVEN)
                        : fxInfo.convert(request.amount(), CurrencyContext.SOURCE)
        );

        var destinationLedgerEntry = ledgerPostingService.post(
                bankTransaction,
                destinationAccount.getLedgerAccount(),
                EntryDirection.CREDIT,
                fxInfo == null
                        ? request.amount().setScale(2, RoundingMode.HALF_EVEN)
                        : fxInfo.convert(request.amount(), CurrencyContext.DESTINATION)
        );

        if(isCrossCurrency) {
            ledgerPostingService.postFxClearing(bankTransaction);
        }

        ledgerPostingService.complete(bankTransaction);
        var savedTransaction = bankTransactionRepository.save(bankTransaction);

        Customer recipient = destinationAccount.getCustomer();
        if (!recipient.getEmail().equals(senderEmail)) {
            String destinationAccountNumber = destinationAccount.getAccountNumber();
            outboxService.record(
                    AggregateType.TRANSFER,
                    savedTransaction.getReference(),
                    IncomingTransferReceived.TYPE,
                    IncomingTransferReceived.VERSION,
                    new IncomingTransferReceived(
                            savedTransaction.getReference(),
                            recipient.getEmail(),
                            destinationAccount.getName(),
                            destinationAccountNumber.substring(destinationAccountNumber.length() - 4),
                            destinationLedgerEntry.getAmount(),
                            destinationLedgerEntry.getCurrency(),
                            sourceAccount.getCustomer().getFullName()
                    )
            );
        }

        idempotencyService.save(
                IdempotencyRecord.createNew(
                        idempotencyKey,
                        requestHash,
                        sourceAccount.getCustomer(),
                        savedTransaction.getReference()
                )
        );

        return TransferMapper.toResponse(
                savedTransaction,
                sourceLedgerEntry,
                sourceAccount.getAccountNumber(),
                destinationAccount.getAccountNumber()
        );
    }
}
