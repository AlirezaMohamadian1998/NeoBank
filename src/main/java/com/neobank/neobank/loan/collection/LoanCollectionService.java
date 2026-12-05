package com.neobank.neobank.loan.collection;

import com.neobank.neobank.idempotency.IdempotencyKeyRaceException;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.idempotency.IdempotencyService;
import com.neobank.neobank.idempotency.RequestHasher;
import com.neobank.neobank.ledger.InsufficientFundsException;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanMapper;
import com.neobank.neobank.loan.LoanNotFoundException;
import com.neobank.neobank.loan.LoanProperties;
import com.neobank.neobank.loan.LoanRepository;
import com.neobank.neobank.loan.LoanStatus;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentRequest;
import com.neobank.neobank.loan.collection.dto.LoanRepaymentScope;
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

    private final LoanRepository loanRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final LoanChargePostingService loanChargePostingService;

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

        // a frozen repayment account counts as a missed collection, like a short balance
        if(loan.getStatus() == LoanStatus.PAID_OFF || loan.getRepaymentAccount().getStatus() == LedgerAccountStatus.FROZEN) {
            return;
        }

        for(LoanInstallment installment : loan.getUnpaidInstallmentsDueBy(today)) {
            if(loan.getRepaymentAccount().getAvailableBalance().compareTo(getAmountToCollect(installment, today)) < 0) {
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
        Loan loan = loanRepository.findAndLockByLoanReferenceAndCustomer_Email(loanReference, customerEmail)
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

        loan.ensureActive();

        List<LoanInstallment> installmentsToPay = new ArrayList<>(loan.getUnpaidInstallmentsDueBy(today));

        if(request.scope() == LoanRepaymentScope.DUE_OVERDUE_AND_CURRENT) {
            loan.getCurrentInstallmentIfUnpaid(today).ifPresent(installmentsToPay::add);
        }

        if(installmentsToPay.isEmpty()) {
            throw new NothingToRepayException("There is nothing to repay for this loan right now");
        }

        BigDecimal total = installmentsToPay.stream()
                .map(installment -> getAmountToCollect(installment, today))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        loan.getRepaymentAccount().getLedgerAccount().ensureCanDebit();

        if(loan.getRepaymentAccount().getAvailableBalance().compareTo(total) < 0) {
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

    private BigDecimal getAmountToCollect(LoanInstallment installment, LocalDate today) {
        return installment.getAmount()
                .add(installment.getLateFee(today, loanProperties))
                .add(installment.getPenaltyInterest(today, loanProperties));
    }

    private void collectInstallment(Loan loan, LoanInstallment installment, LocalDate today) {
        BigDecimal amountToCollect = getAmountToCollect(installment, today);
        LoanInstallmentCharges charges = loanChargePostingService.postCharges(loan, installment, today);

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
}
