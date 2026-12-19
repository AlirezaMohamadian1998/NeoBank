package com.neobank.neobank.loan.payoff;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.ledger.InsufficientFundsException;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanMapper;
import com.neobank.neobank.loan.LoanNotFoundException;
import com.neobank.neobank.loan.LoanProperties;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.loan.collection.LoanChargePostingService;
import com.neobank.neobank.loan.collection.LoanInstallmentCharges;
import com.neobank.neobank.loan.dto.LoanResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffQuoteResponse;
import com.neobank.neobank.loan.payoff.dto.LoanPayoffRequest;
import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.BankTransactionRepository;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionType;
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
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LoanPayoffService {

    private final LoanRepository loanRepository;

    private final AccountRepository accountRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final LoanChargePostingService loanChargePostingService;

    private final LedgerPostingService ledgerPostingService;

    private final ReferenceGenerator referenceGenerator;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final LoanPayoffQuoteCache loanPayoffQuoteCache;

    private final LoanProperties loanProperties;

    private final Clock clock;

    @Transactional(readOnly = true)
    public LoanPayoffQuoteResponse quotePayoff(String loanReference, String customerEmail) {
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_Email(loanReference, customerEmail)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        loan.ensureActive();

        LocalDate today = LocalDate.now(clock);
        LoanPayoffQuoteResponse breakdown = breakDownPayoff(
                loan,
                today,
                UUID.randomUUID().toString(),
                today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        loanPayoffQuoteCache.put(customerEmail, new LoanPayoffQuote(
                breakdown.quoteId(),
                loanReference,
                breakdown.payoffAmount(),
                loan.getLedgerAccount().getVersion(),
                breakdown.expiresAt()
        ));

        return breakdown;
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
    public LoanResponse payOff(String loanReference, LoanPayoffRequest request, String customerEmail, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel Collection's committed payments are visible below.
        Loan loan = loanRepository.findAndLockByLoanReferenceAndCustomer_Email(loanReference, customerEmail)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        LocalDate today = LocalDate.now(clock);

        String requestHash = requestHasher.hashRequest(String.join(
                "|",
                TransactionType.LOAN_PAYOFF.name(),
                loanReference,
                request.quoteId(),
                request.payoffAccountNumber() != null ? request.payoffAccountNumber() : ""
        ));

        if(idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash).isPresent()) {
            return LoanMapper.toResponse(loan, today, loanProperties);
        }

        loan.ensureActive();

        Account payerAccount = request.payoffAccountNumber() == null
                ? loan.getRepaymentAccount()
                : accountRepository.findByAccountNumberAndCustomer_Email(request.payoffAccountNumber(), customerEmail)
                        .orElseThrow(AccountNotFoundException::new);

        loan.ensureCanBeRepaidFrom(payerAccount);

        LoanPayoffQuote quote = loanPayoffQuoteCache.get(customerEmail, loanReference, request.quoteId())
                .filter(cachedQuote -> Instant.now(clock).isBefore(cachedQuote.expiresAt()))
                .orElseThrow(() -> new LoanPayoffQuoteExpiredException("Payoff quote not found or expired"));

        if(!quote.ledgerVersion().equals(loan.getLedgerAccount().getVersion())) {
            throw new LoanPayoffQuoteExpiredException("The loan changed after the quote was made");
        }

        LoanPayoffQuoteResponse breakdown = breakDownPayoff(loan, today, quote.quoteId(), quote.expiresAt());

        if(breakdown.payoffAmount().compareTo(quote.payoffAmount()) != 0) {
            throw new IllegalStateException(
                    "Payoff amount " + breakdown.payoffAmount().toPlainString() + " differs from quoted " + quote.payoffAmount().toPlainString()
            );
        }

        if(payerAccount.getAvailableBalance().compareTo(breakdown.payoffAmount()) < 0) {
            throw new InsufficientFundsException();
        }

        // Interest, fees and penalties move inside the bank first, so the customer sees one line for the full amount.
        for(LoanInstallment installment : loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(today))) {
            LoanInstallmentCharges charges = loanChargePostingService.postCharges(loan, installment, today);

            installment.recordInterestAndPenalties(
                    charges.interestTransaction(),
                    charges.lateFeeTransaction(),
                    charges.penaltyInterestTransaction()
            );
        }

        BankTransaction payoffTransaction = BankTransaction.createNew(
                breakdown.payoffAmount(),
                loan.getCurrency(),
                TransactionType.LOAN_PAYOFF,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(payoffTransaction, payerAccount.getLedgerAccount(), EntryDirection.DEBIT, breakdown.payoffAmount());
        ledgerPostingService.post(payoffTransaction, loan.getLedgerAccount(), EntryDirection.CREDIT, breakdown.payoffAmount());

        ledgerPostingService.complete(payoffTransaction);

        loan.recordPayoff(bankTransactionRepository.save(payoffTransaction));
        loan.getLedgerAccount().close(Instant.now(clock));

        idempotencyService.save(IdempotencyRecord.createNew(
                idempotencyKey,
                requestHash,
                loan.getCustomer(),
                loan.getLoanReference()
        ));

        return LoanMapper.toResponse(loan, today, loanProperties);
    }

    private LoanPayoffQuoteResponse breakDownPayoff(Loan loan, LocalDate today, String quoteId, Instant expiresAt) {
        BigDecimal overdueAmount = BigDecimal.ZERO.setScale(2);
        BigDecimal lateFees = BigDecimal.ZERO.setScale(2);
        BigDecimal penaltyInterest = BigDecimal.ZERO.setScale(2);
        BigDecimal currentInstallmentAmount = BigDecimal.ZERO.setScale(2);
        BigDecimal remainingPrincipalAfterInstallments = loan.getOutstandingPrincipal();

        for(LoanInstallment installment : loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(today))) {
            if(!installment.getDueDate().isBefore(today)) {
                currentInstallmentAmount = installment.getAmount();
            } else {
                overdueAmount = overdueAmount.add(installment.getAmount());
            }

            lateFees = lateFees.add(installment.getLateFee(today, loanProperties));
            penaltyInterest = penaltyInterest.add(installment.getPenaltyInterest(today, loanProperties));
            remainingPrincipalAfterInstallments = remainingPrincipalAfterInstallments.subtract(installment.getPrincipalAmount());
        }

        return new LoanPayoffQuoteResponse(
                quoteId,
                loan.getLoanReference(),
                loan.getCurrency(),
                overdueAmount,
                lateFees,
                penaltyInterest,
                currentInstallmentAmount,
                remainingPrincipalAfterInstallments,
                overdueAmount.add(lateFees).add(penaltyInterest).add(currentInstallmentAmount).add(remainingPrincipalAfterInstallments),
                expiresAt
        );
    }
}
