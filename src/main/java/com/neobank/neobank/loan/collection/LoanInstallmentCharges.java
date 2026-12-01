package com.neobank.neobank.loan.collection;

import com.neobank.neobank.transaction.BankTransaction;

public record LoanInstallmentCharges(
        BankTransaction interestTransaction,
        BankTransaction lateFeeTransaction,
        BankTransaction penaltyInterestTransaction
) {
}
