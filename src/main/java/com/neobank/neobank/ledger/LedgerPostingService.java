package com.neobank.neobank.ledger;

import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.internalaccount.InternalAccountRepository;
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

    private final InternalAccountRepository internalAccountRepository;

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

    // Balances each currency of a cross-currency transaction against that currency's FX clearing account.
    // shortcut: clearing rows are loaded and updated in CurrencyCode order, which is the flush (lock) order only
    // while hibernate.order_updates is off; with it on, flush goes by id (seed order TRY,USD,EUR,GBP), revisit
    public void postFxClearing(BankTransaction transaction) {
        transaction.getNetAmountsByCurrency().forEach((currency, netAmount) -> {
            if (netAmount.signum() == 0) {
                return;
            }

            LedgerAccount clearingAccount = internalAccountRepository
                    .findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, currency)
                    .orElseThrow(() -> new IllegalStateException("FX clearing account not found for " + currency))
                    .getLedgerAccount();

            EntryDirection direction = netAmount.signum() > 0 ? EntryDirection.CREDIT : EntryDirection.DEBIT;

            post(transaction, clearingAccount, direction, netAmount.abs());
        });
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
