package com.neobank.neobank.internalaccount;

import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;

@UtilityClass
public class FxClearingAccountFixtures {

    public static void createFxClearingAccounts(InternalAccountRepository internalAccountRepository) {
        for (CurrencyCode currency : CurrencyCode.values()) {
            LedgerAccount ledgerAccount = LedgerAccount.createNew(
                    "fc%030d".formatted(currency.ordinal()),
                    LedgerAccountType.LIABILITY,
                    currency,
                    null,
                    null
            );

            internalAccountRepository.save(InternalAccount.createNew(InternalAccountPurpose.FX_CLEARING, ledgerAccount));
        }
    }

    public static BigDecimal fxClearingBalance(InternalAccountRepository internalAccountRepository, CurrencyCode currency) {
        return internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, currency)
                .orElseThrow()
                .getLedgerAccount()
                .getBalance();
    }
}
