package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.FxInfo;
import com.neobank.neobank.transaction.FxRate;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.detail.dto.FxRatesResponse;
import com.neobank.neobank.transaction.detail.dto.TransactionEntryResponse;
import com.neobank.neobank.transaction.detail.dto.TransactionSummary;

import java.util.List;

public class TransactionDetailMapper {

    public static TransactionSummary toSummary(BankTransaction transaction, List<TransactionEntryResponse> entries) {
        FxInfo fxInfo = transaction.getFxInfo();
        FxRatesResponse fx = null;

        if(fxInfo != null) {
            FxRate source = fxInfo.getFxRate(CurrencyContext.SOURCE);
            FxRate destination = fxInfo.getFxRate(CurrencyContext.DESTINATION);

            fx = new FxRatesResponse(source.getCurrency(), source.getRate(), destination.getCurrency(), destination.getRate());
        }

        return new TransactionSummary(
                transaction.getReference(),
                transaction.getTransactionType(),
                transaction.getStatus(),
                transaction.getCreatedAt(),
                transaction.getNote(),
                transaction.getRequestedAmount(),
                transaction.getRequestedCurrency(),
                fx,
                entries
        );
    }

    public static TransactionEntryResponse toEntryResponse(LedgerEntry entry, String accountNumber) {
        return new TransactionEntryResponse(
                entry.getReference(),
                accountNumber,
                entry.getDirection(),
                entry.getAmount(),
                entry.getCurrency(),
                entry.getBalanceAfter()
        );
    }
}
