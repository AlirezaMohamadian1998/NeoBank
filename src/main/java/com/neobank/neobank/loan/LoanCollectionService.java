package com.neobank.neobank.loan;

import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerPostingService;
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

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class LoanCollectionService {

    private final LoanRepository loanRepository;

    private final BankTransactionRepository bankTransactionRepository;

    private final InternalAccountRepository internalAccountRepository;

    private final LedgerPostingService ledgerPostingService;

    private final ReferenceGenerator referenceGenerator;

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

        for(LoanInstallment installment : loan.getInstallments()) {
            if(installment.getRepaymentTransaction() != null) {
                continue;
            }

            if(installment.getDueDate().isAfter(today)
                    || loan.getRepaymentAccount().getBalance().compareTo(installment.getAmount()) < 0) {
                break;
            }

            collectInstallment(loan, installment);
        }
    }

    public void collectInstallment(Loan loan, LoanInstallment installment) {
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

        BankTransaction repaymentTransaction = BankTransaction.createNew(
                installment.getAmount(),
                loan.getCurrency(),
                TransactionType.LOAN_REPAYMENT,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(repaymentTransaction, loan.getRepaymentAccount().getLedgerAccount(), EntryDirection.DEBIT, installment.getAmount());
        ledgerPostingService.post(repaymentTransaction, loan.getLedgerAccount(), EntryDirection.CREDIT, installment.getAmount());

        repaymentTransaction.complete();

        installment.recordPayment(interestTransaction, bankTransactionRepository.save(repaymentTransaction));

        if(loan.getNextUnpaidInstallment().isEmpty()) {
            loan.getLedgerAccount().close();
        }
    }
}
