package com.neobank.neobank.internalaccount;

import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import static org.mockito.Mockito.lenient;

@UtilityClass
public class FxClearingAccountFixtures {

    public static void createFxClearingAccounts(InternalAccountRepository internalAccountRepository) {
        for (CurrencyCode currency : CurrencyCode.values()) {
            internalAccountRepository.save(InternalAccount.createNew(InternalAccountPurpose.FX_CLEARING, fxClearingLedger(currency)));
        }
    }

    public static void stubFxClearingAccounts(InternalAccountRepository internalAccountRepository) {
        for (CurrencyCode currency : CurrencyCode.values()) {
            lenient().when(internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, currency))
                    .thenReturn(Optional.of(InternalAccount.createNew(InternalAccountPurpose.FX_CLEARING, fxClearingLedger(currency))));
        }
    }

    public static BigDecimal fxClearingBalance(InternalAccountRepository internalAccountRepository, CurrencyCode currency) {
        return internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, currency)
                .orElseThrow()
                .getLedgerAccount()
                .getBalance();
    }

    public static LedgerAccount fxClearingLedger(CurrencyCode currency) {
        return LedgerAccount.createNew(UUID.randomUUID().toString().replace("-", ""), LedgerAccountType.LIABILITY, currency, null, null);
    }

    // For transactions built entry by entry in tests: balances each currency the way LedgerPostingService.postFxClearing does.
    public static void addFxClearingEntries(BankTransaction transaction, Function<CurrencyCode, LedgerAccount> clearingLedgerFor) {
        transaction.getNetAmountsByCurrency().forEach((currency, netAmount) -> {
            if (netAmount.signum() == 0) {
                return;
            }

            LedgerAccount clearingLedger = clearingLedgerFor.apply(currency);
            BigDecimal amount = netAmount.abs();

            if (netAmount.signum() > 0) {
                transaction.addEntry(UUID.randomUUID().toString().replace("-", ""), amount, clearingLedger.credit(amount), EntryDirection.CREDIT, clearingLedger);
            } else {
                transaction.addEntry(UUID.randomUUID().toString().replace("-", ""), amount, clearingLedger.debit(amount), EntryDirection.DEBIT, clearingLedger);
            }
        });
    }
}
