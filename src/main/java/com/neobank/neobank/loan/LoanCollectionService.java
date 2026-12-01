package com.neobank.neobank.loan;

import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.InsufficientFundsException;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.dto.LoanRepaymentRequest;
import com.neobank.neobank.loan.dto.LoanRepaymentScope;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class LoanCollectionService {

    record InstallmentCharges(
            BankTransaction interestTransaction,
            BankTransaction lateFeeTransaction,
            BankTransaction penaltyInterestTransaction
    ) {
    }

    private final LoanRepository loanRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final InternalAccountRepository internalAccountRepository;

    private final LedgerPostingService ledgerPostingService;

    private final ReferenceGenerator referenceGenerator;

    private final IdempotencyService idempotencyService;

    private final RequestHasher requestHasher;

    private final LoanProperties loanProperties;

    private final Clock clock;

    @Transactional
    @Retryable(
            maxRetries = 4,
            delay = 200,
            multiplier = 2,
            maxDelay = 4000,
            jitter = 50,
            includes = ConcurrencyFailureException.class
    )
    public void collectDueInstallments(Long loanId, LocalDate today) {
        Loan loan = loanRepository.findAndLockById(loanId)
                .orElseThrow(() -> new IllegalArgumentException("Loan not found"));

        if(loan.getStatus() == LoanStatus.PAID_OFF) {
            return;
        }

        for(LoanInstallment installment : loan.getUnpaidInstallmentsDueBy(today)) {
            if(loan.getRepaymentAccount().getBalance().compareTo(getAmountToCollect(loan, installment, today)) < 0) {
                break;
            }

            collectInstallment(loan, installment, today);
        }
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
    public LoanResponse repay(String loanReference, LoanRepaymentRequest request, String customerEmail, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);

        // The lock must be the first query, so a parallel Collection's committed payments are visible below.
        Loan loan = loanRepository.findAndLockByLoanReferenceAndCustomer_EmailIgnoreCase(loanReference, customerEmail)
                .orElseThrow(() -> new LoanNotFoundException("Loan not found"));

        LocalDate today = LocalDate.now(clock);

        String requestHash = requestHasher.hashRequest(String.join(
                "|",
                TransactionType.LOAN_REPAYMENT.name(),
                loanReference,
                request.scope().name()
        ));

        if(idempotencyService.findAndValidateRecord(idempotencyKey, customerEmail, requestHash).isPresent()) {
            return LoanMapper.toResponse(loan, today);
        }

        if(loan.getStatus() == LoanStatus.PAID_OFF) {
            throw new LoanPaidOffException("A paid off loan cannot be repaid");
        }

        List<LoanInstallment> installmentsToPay = new ArrayList<>(loan.getUnpaidInstallmentsDueBy(today));

        if(request.scope() == LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT) {
            loan.getCurrentInstallmentIfUnpaid(today).ifPresent(installmentsToPay::add);
        }

        if(installmentsToPay.isEmpty()) {
            throw new NothingToRepayException("There is nothing to repay for this loan right now");
        }

        BigDecimal total = installmentsToPay.stream()
                .map(installment -> getAmountToCollect(loan, installment, today))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if(loan.getRepaymentAccount().getBalance().compareTo(total) < 0) {
            throw new InsufficientFundsException();
        }

        installmentsToPay.forEach(installment -> collectInstallment(loan, installment, today));

        idempotencyService.save(IdempotencyRecord.createNew(
                idempotencyKey,
                requestHash,
                loan.getCustomer(),
                loan.getLoanReference()
        ));

        return LoanMapper.toResponse(loan, today);
    }

    private BigDecimal getAmountToCollect(Loan loan, LoanInstallment installment, LocalDate today) {
        return installment.getAmount()
                .add(getLateFee(loan, installment, today))
                .add(installment.getPenaltyInterest(today, loanProperties.penaltyInterestMargin()));
    }

    private BigDecimal getLateFee(Loan loan, LoanInstallment installment, LocalDate today) {
        return installment.getLateFee(today, loanProperties.lateFeeGraceDays(), loanProperties.getLateFee(loan.getCurrency()));
    }

    private void collectInstallment(Loan loan, LoanInstallment installment, LocalDate today) {
        BigDecimal amountToCollect = getAmountToCollect(loan, installment, today);
        InstallmentCharges charges = postCharges(loan, installment, today);

        BankTransaction repaymentTransaction = BankTransaction.createNew(
                amountToCollect,
                loan.getCurrency(),
                TransactionType.LOAN_REPAYMENT,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(repaymentTransaction, loan.getRepaymentAccount().getLedgerAccount(), EntryDirection.DEBIT, amountToCollect);
        ledgerPostingService.post(repaymentTransaction, loan.getLedgerAccount(), EntryDirection.CREDIT, amountToCollect);

        repaymentTransaction.complete();

        installment.recordPayment(
                charges.interestTransaction(),
                charges.lateFeeTransaction(),
                charges.penaltyInterestTransaction(),
                bankTransactionRepository.save(repaymentTransaction)
        );

        if(loan.getNextUnpaidInstallment().isEmpty()) {
            loan.getLedgerAccount().close();
        }
    }

    // Charged to the loan ledger, so the customer's single repayment or payoff line covers them.
    InstallmentCharges postCharges(Loan loan, LoanInstallment installment, LocalDate today) {
        BigDecimal lateFee = getLateFee(loan, installment, today);
        BankTransaction lateFeeTransaction = null;

        if(lateFee.signum() > 0) {
            LedgerAccount feeIncomeLedger = internalAccountRepository
                    .findByPurposeAndCurrency(InternalAccountPurpose.FEE_INCOME, loan.getCurrency())
                    .orElseThrow(() -> new IllegalStateException("Fee income account not found for " + loan.getCurrency()))
                    .getLedgerAccount();

            lateFeeTransaction = BankTransaction.createNew(
                    lateFee,
                    loan.getCurrency(),
                    TransactionType.LOAN_LATE_FEE,
                    referenceGenerator.generate(),
                    null
            );

            ledgerPostingService.post(lateFeeTransaction, loan.getLedgerAccount(), EntryDirection.DEBIT, lateFee);
            ledgerPostingService.post(lateFeeTransaction, feeIncomeLedger, EntryDirection.CREDIT, lateFee);

            lateFeeTransaction.complete();
            lateFeeTransaction = bankTransactionRepository.save(lateFeeTransaction);
        }

        BigDecimal penaltyInterest = installment.getPenaltyInterest(today, loanProperties.penaltyInterestMargin());
        BankTransaction penaltyInterestTransaction = null;

        if(penaltyInterest.signum() > 0) {
            LedgerAccount interestIncomeLedger = internalAccountRepository
                    .findByPurposeAndCurrency(InternalAccountPurpose.INTEREST_INCOME, loan.getCurrency())
                    .orElseThrow(() -> new IllegalStateException("Interest income account not found for " + loan.getCurrency()))
                    .getLedgerAccount();

            penaltyInterestTransaction = BankTransaction.createNew(
                    penaltyInterest,
                    loan.getCurrency(),
                    TransactionType.LOAN_PENALTY_INTEREST,
                    referenceGenerator.generate(),
                    null
            );

            ledgerPostingService.post(penaltyInterestTransaction, loan.getLedgerAccount(), EntryDirection.DEBIT, penaltyInterest);
            ledgerPostingService.post(penaltyInterestTransaction, interestIncomeLedger, EntryDirection.CREDIT, penaltyInterest);

            penaltyInterestTransaction.complete();
            penaltyInterestTransaction = bankTransactionRepository.save(penaltyInterestTransaction);
        }

        BankTransaction interestTransaction = null;

        if(installment.getInterestAmount().signum() > 0) {
            LedgerAccount interestIncomeLedger = internalAccountRepository
                    .findByPurposeAndCurrency(InternalAccountPurpose.INTEREST_INCOME, loan.getCurrency())
                    .orElseThrow(() -> new IllegalStateException("Interest income account not found for " + loan.getCurrency()))
                    .getLedgerAccount();

            interestTransaction = BankTransaction.createNew(
                    installment.getInterestAmount(),
                    loan.getCurrency(),
                    TransactionType.LOAN_INTEREST,
                    referenceGenerator.generate(),
                    null
            );

            ledgerPostingService.post(interestTransaction, loan.getLedgerAccount(), EntryDirection.DEBIT, installment.getInterestAmount());
            ledgerPostingService.post(interestTransaction, interestIncomeLedger, EntryDirection.CREDIT, installment.getInterestAmount());

            interestTransaction.complete();
            interestTransaction = bankTransactionRepository.save(interestTransaction);
        }

        return new InstallmentCharges(interestTransaction, lateFeeTransaction, penaltyInterestTransaction);
    }
}
