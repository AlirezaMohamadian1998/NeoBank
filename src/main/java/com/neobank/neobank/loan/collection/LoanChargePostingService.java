package com.neobank.neobank.loan.collection;

import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
import com.neobank.neobank.ledger.LedgerPostingService;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.loan.LoanInstallment;
import com.neobank.neobank.loan.LoanProperties;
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
        return new LoanInstallmentCharges(
                post(loan, installment.getInterestAmount(), TransactionType.LOAN_INTEREST, InternalAccountPurpose.INTEREST_INCOME),
                post(loan, installment.getLateFee(today, loanProperties), TransactionType.LOAN_LATE_FEE, InternalAccountPurpose.FEE_INCOME),
                post(loan, installment.getPenaltyInterest(today, loanProperties), TransactionType.LOAN_PENALTY_INTEREST, InternalAccountPurpose.INTEREST_INCOME)
        );
    }

    private BankTransaction post(Loan loan, BigDecimal amount, TransactionType type, InternalAccountPurpose incomePurpose) {
        if(amount.signum() <= 0) {
            return null;
        }

        InternalAccount incomeAccount = internalAccountRepository
                .findByPurposeAndCurrency(incomePurpose, loan.getCurrency())
                .orElseThrow(() -> new IllegalStateException(incomePurpose + " account not found for " + loan.getCurrency()));

        BankTransaction transaction = BankTransaction.createNew(
                amount,
                loan.getCurrency(),
                type,
                referenceGenerator.generate(),
                null
        );

        ledgerPostingService.post(transaction, loan.getLedgerAccount(), EntryDirection.DEBIT, amount);
        ledgerPostingService.postInternal(transaction, incomeAccount, EntryDirection.CREDIT, amount);

        ledgerPostingService.complete(transaction);

        return bankTransactionRepository.save(transaction);
    }
}
