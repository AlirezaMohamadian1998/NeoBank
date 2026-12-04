package com.neobank.neobank.ledger;

import com.neobank.neobank.shared.reference.ReferenceGenerator;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class LedgerPostingService {

    private final ReferenceGenerator referenceGenerator;

    public LedgerEntry post(
            BankTransaction transaction,
            LedgerAccount ledgerAccount,
            EntryDirection direction,
            BigDecimal amount
    ) {
        ensureCanPost(transaction, ledgerAccount, direction);

        String entryReference = referenceGenerator.generate();

        BigDecimal balanceAfter = switch (direction) {
            case CREDIT -> ledgerAccount.credit(amount);
            case DEBIT -> ledgerAccount.debit(amount);
        };

        return transaction.addEntry(entryReference, amount, balanceAfter, direction, ledgerAccount);
    }

    // Posts a debit paid from a hold and releases that hold in the same step.
    public LedgerEntry postDebitFromHold(
            BankTransaction transaction,
            LedgerAccount ledgerAccount,
            BigDecimal heldAmount,
            BigDecimal debitAmount
    ) {
        ensureCanPost(transaction, ledgerAccount, EntryDirection.DEBIT);

        String entryReference = referenceGenerator.generate();

        BigDecimal balanceAfter = ledgerAccount.debitFromHold(heldAmount, debitAmount);

        return transaction.addEntry(entryReference, debitAmount, balanceAfter, EntryDirection.DEBIT, ledgerAccount);
    }

    private void ensureCanPost(BankTransaction transaction, LedgerAccount ledgerAccount, EntryDirection direction) {
        if(transaction == null) {
            throw new IllegalArgumentException("transaction must not be null");
        }

        if(ledgerAccount == null) {
            throw new IllegalArgumentException("ledgerAccount must not be null");
        }

        if(direction == null) {
            throw new IllegalArgumentException("direction must not be null");
        }

        if(!transaction.getStatus().equals(TransactionStatus.PENDING)) {
            throw new IllegalStateException("transaction must be pending");
        }
    }
}
