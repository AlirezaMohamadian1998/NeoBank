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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class LoanChargePostingService {

    private final BankTransactionRepository bankTransactionRepository;

    private final InternalAccountRepository internalAccountRepository;

    private final LedgerPostingService ledgerPostingService;

    private final ReferenceGenerator referenceGenerator;

    private final LoanProperties loanProperties;

    // Charged to the loan ledger, so the customer's single repayment or payoff line covers them.
    public LoanInstallmentCharges postCharges(Loan loan, LoanInstallment installment, LocalDate today) {
        BigDecimal lateFee = installment.getLateFee(
                today,
                loanProperties.lateFeeGraceDays(),
                loanProperties.getLateFee(loan.getCurrency())
        );
        BigDecimal penaltyInterest = installment.getPenaltyInterest(today, loanProperties.penaltyInterestMargin());

        return new LoanInstallmentCharges(
                post(loan, installment.getInterestAmount(), TransactionType.LOAN_INTEREST, InternalAccountPurpose.INTEREST_INCOME),
                post(loan, lateFee, TransactionType.LOAN_LATE_FEE, InternalAccountPurpose.FEE_INCOME),
                post(loan, penaltyInterest, TransactionType.LOAN_PENALTY_INTEREST, InternalAccountPurpose.INTEREST_INCOME)
        );
    }

    private BankTransaction post(Loan loan, BigDecimal amount, TransactionType type, InternalAccountPurpose incomePurpose) {
        if(amount.signum() <= 0) {
            return null;
        }

        LedgerAccount incomeLedger = internalAccountRepository
                .findByPurposeAndCurrency(incomePurpose, loan.getCurrency())
                .orElseThrow(() -> new IllegalStateException(incomePurpose + " account not found for " + loan.getCurrency()))
                .getLedgerAccount();

        BankTransaction transaction = BankTransaction.createNew(
                amount,
                loan.getCurrency(),
                type,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(transaction, loan.getLedgerAccount(), EntryDirection.DEBIT, amount);
        ledgerPostingService.post(transaction, incomeLedger, EntryDirection.CREDIT, amount);

        transaction.complete();

        return bankTransactionRepository.save(transaction);
    }
}
