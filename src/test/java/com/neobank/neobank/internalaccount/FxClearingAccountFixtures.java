package com.neobank.neobank.internalaccount;

import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.util.Optional;

import static org.mockito.Mockito.lenient;

@UtilityClass
public class FxClearingAccountFixtures {

    public static void createFxClearingAccounts(InternalAccountRepository internalAccountRepository) {
        for (CurrencyCode currency : CurrencyCode.values()) {
            internalAccountRepository.save(fxClearingAccount(currency));
        }
    }

    public static void stubFxClearingAccounts(InternalAccountRepository internalAccountRepository) {
        for (CurrencyCode currency : CurrencyCode.values()) {
            lenient().when(internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, currency))
                    .thenReturn(Optional.of(fxClearingAccount(currency)));
        }
    }

    public static BigDecimal fxClearingBalance(InternalAccountRepository internalAccountRepository, CurrencyCode currency) {
        return internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, currency)
                .orElseThrow()
                .getLedgerAccount()
                .getBalance();
    }

    private static InternalAccount fxClearingAccount(CurrencyCode currency) {
        LedgerAccount ledgerAccount = LedgerAccount.createNew(
                "fc%030d".formatted(currency.ordinal()),
                LedgerAccountType.LIABILITY,
                currency,
                null,
                null
        );

        return InternalAccount.createNew(InternalAccountPurpose.FX_CLEARING, ledgerAccount);
    }
}
