package com.neobank.neobank.loan;

import com.neobank.neobank.transaction.BankTransaction;

public record LoanInstallmentCharges(
        BankTransaction interestTransaction,
        BankTransaction lateFeeTransaction,
        BankTransaction penaltyInterestTransaction
) {
}
