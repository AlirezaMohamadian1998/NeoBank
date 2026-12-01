package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.account.AccountRepository;
import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.ledger.InsufficientFundsException;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.dto.LoanPayoffQuoteResponse;
import com.neobank.neobank.loan.dto.LoanPayoffRequest;
import com.neobank.neobank.loan.dto.LoanResponse;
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
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LoanPayoffService {

    private record PayoffBreakdown(
            List<LoanInstallment> installments,
            BigDecimal overdueAmount,
            BigDecimal lateFees,
            BigDecimal penaltyInterest,
            BigDecimal currentInstallmentAmount,
            BigDecimal remainingPrincipalAfterInstallments,
            BigDecimal payoffAmount
    ) {
    }

    private final LoanRepository loanRepository;

    private final AccountRepository accountRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final LoanCollectionService loanCollectionService;

    private final LedgerPostingService ledgerPostingService;

    private final ReferenceGenerator referenceGenerator;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final LoanPayoffQuoteCache loanPayoffQuoteCache;

    private final LoanProperties loanProperties;

    private final Clock clock;

    @Transactional(readOnly = true)
    public LoanPayoffQuoteResponse quotePayoff(String loanReference, String customerEmail) {
        Loan loan = loanRepository.findByLoanReferenceAndCustomer_EmailIgnoreCase(loanReference, customerEmail)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        if(loan.getStatus() == LoanStatus.PAID_OFF) {
            throw new LoanPaidOffException("A paid off loan cannot be paid off again");
        }

        LocalDate today = LocalDate.now(clock);
        PayoffBreakdown breakdown = breakDownPayoff(loan, today);

        LoanPayoffQuote quote = new LoanPayoffQuote(
                UUID.randomUUID().toString(),
                loanReference,
                breakdown.payoffAmount(),
                loan.getLedgerAccount().getVersion(),
                today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
        );

        loanPayoffQuoteCache.put(customerEmail, quote);

        return new LoanPayoffQuoteResponse(
                quote.quoteId(),
                loanReference,
                loan.getCurrency(),
                breakdown.overdueAmount(),
                breakdown.lateFees(),
                breakdown.penaltyInterest(),
                breakdown.currentInstallmentAmount(),
                breakdown.remainingPrincipalAfterInstallments(),
                breakdown.payoffAmount(),
                quote.expiresAt()
        );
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
        Loan loan = loanRepository.findAndLockByLoanReferenceAndCustomer_EmailIgnoreCase(loanReference, customerEmail)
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
            return LoanMapper.toResponse(loan, today);
        }

        if(loan.getStatus() == LoanStatus.PAID_OFF) {
            throw new LoanPaidOffException("A paid off loan cannot be paid off again");
        }

        Account payerAccount = request.payoffAccountNumber() == null
                ? loan.getRepaymentAccount()
                : accountRepository.findByAccountNumberAndCustomer_EmailIgnoreCase(request.payoffAccountNumber(), customerEmail)
                        .orElseThrow(AccountNotFoundException::new);

        loan.ensureCanBeRepaidFrom(payerAccount);

        LoanPayoffQuote quote = loanPayoffQuoteCache.get(customerEmail, loanReference, request.quoteId())
                .filter(cachedQuote -> Instant.now(clock).isBefore(cachedQuote.expiresAt()))
                .orElseThrow(() -> new LoanPayoffQuoteExpiredException("Payoff quote not found or expired"));

        if(!quote.ledgerVersion().equals(loan.getLedgerAccount().getVersion())) {
            throw new LoanPayoffQuoteExpiredException("The loan changed after the quote was made");
        }

        PayoffBreakdown breakdown = breakDownPayoff(loan, today);

        if(breakdown.payoffAmount().compareTo(quote.payoffAmount()) != 0) {
            throw new IllegalStateException(
                    "Payoff amount " + breakdown.payoffAmount().toPlainString() + " differs from quoted " + quote.payoffAmount().toPlainString()
            );
        }

        if(payerAccount.getBalance().compareTo(breakdown.payoffAmount()) < 0) {
            throw new InsufficientFundsException();
        }

        // Interest, fees and penalties move inside the bank first, so the customer sees one line for the full amount.
        for(LoanInstallment installment : breakdown.installments()) {
            LoanCollectionService.InstallmentCharges charges =
                    loanCollectionService.postCharges(loan, installment, today);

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

        payoffTransaction.complete();

        loan.recordPayoff(bankTransactionRepository.save(payoffTransaction));
        loan.getLedgerAccount().close();

        idempotencyService.save(IdempotencyRecord.createNew(
                idempotencyKey,
                requestHash,
                loan.getCustomer(),
                loan.getLoanReference()
        ));

        return LoanMapper.toResponse(loan, today);
    }

    private PayoffBreakdown breakDownPayoff(Loan loan, LocalDate today) {
        List<LoanInstallment> installments = loan.getUnpaidInstallmentsDueBy(loan.getNextScheduledDueDate(today));

        BigDecimal overdueAmount = BigDecimal.ZERO.setScale(2);
        BigDecimal lateFees = BigDecimal.ZERO.setScale(2);
        BigDecimal penaltyInterest = BigDecimal.ZERO.setScale(2);
        BigDecimal currentInstallmentAmount = BigDecimal.ZERO.setScale(2);
        BigDecimal remainingPrincipalAfterInstallments = loan.getOutstandingPrincipal();

        for(LoanInstallment installment : installments) {
            if(!installment.getDueDate().isBefore(today)) {
                currentInstallmentAmount = installment.getAmount();
            } else {
                overdueAmount = overdueAmount.add(installment.getAmount());
            }

            lateFees = lateFees.add(installment.getLateFee(
                    today,
                    loanProperties.lateFeeGraceDays(),
                    loanProperties.getLateFee(loan.getCurrency())
            ));
            penaltyInterest = penaltyInterest.add(installment.getPenaltyInterest(today, loanProperties.penaltyInterestMargin()));
            remainingPrincipalAfterInstallments = remainingPrincipalAfterInstallments.subtract(installment.getPrincipalAmount());
        }

        BigDecimal payoffAmount = overdueAmount
                .add(lateFees)
                .add(penaltyInterest)
                .add(currentInstallmentAmount)
                .add(remainingPrincipalAfterInstallments);

        return new PayoffBreakdown(
                installments,
                overdueAmount,
                lateFees,
                penaltyInterest,
                currentInstallmentAmount,
                remainingPrincipalAfterInstallments,
                payoffAmount
        );
    }
}
