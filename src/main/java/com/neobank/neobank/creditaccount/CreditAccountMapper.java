package com.neobank.neobank.creditaccount;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.card.credit.CreditCard;
import com.neobank.neobank.creditaccount.dto.CreditAccountCardResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountClosingResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountPayoutResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountRepaymentResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.LedgerEntry;
import lombok.experimental.UtilityClass;

import java.util.List;

@UtilityClass
public class CreditAccountMapper {

    public static CreditAccountResponse toResponse(CreditAccount creditAccount, List<CreditCard> cards) {
        return new CreditAccountResponse(
                creditAccount.getAccountNumber(),
                creditAccount.getCreditLimit(),
                creditAccount.getLedgerAccount().getBalance(),
                creditAccount.getAvailableCredit(),
                creditAccount.getAnnualInterestRate(),
                creditAccount.isClosed() ? null : creditAccount.getNextStatementDate(),
                creditAccount.getCurrency(),
                creditAccount.getClosedAt(),
                cards.stream()
                        .map(card -> new CreditAccountCardResponse(
                                card.getCardReference(),
                                card.getLastFourDigits(),
                                card.getStatus()
                        ))
                        .toList()
        );
    }

    public static CreditAccountRepaymentResponse toRepaymentResponse(
            CreditAccount creditAccount,
            Account sourceAccount,
            BankTransaction transaction,
            LedgerEntry sourceEntry,
            LedgerEntry creditEntry
    ) {
        return new CreditAccountRepaymentResponse(
                transaction.getReference(),
                creditAccount.getAccountNumber(),
                sourceAccount.getAccountNumber(),
                sourceEntry.getAmount(),
                sourceEntry.getCurrency(),
                creditEntry.getAmount(),
                creditEntry.getCurrency(),
                sourceEntry.getBalanceAfter(),
                creditEntry.getBalanceAfter(),
                transaction.getCreatedAt()
        );
    }

    public static CreditAccountClosingResponse toClosingResponse(
            CreditAccount creditAccount,
            Account payoffAccount,
            CreditStatement closingStatement
    ) {
        return new CreditAccountClosingResponse(
                creditAccount.getAccountNumber(),
                payoffAccount.getAccountNumber(),
                closingStatement.getStatementReference(),
                closingStatement.getInterestCharged(),
                creditAccount.getCurrency(),
                creditAccount.getClosedAt()
        );
    }

    public static CreditAccountPayoutResponse toPayoutResponse(
            CreditAccount creditAccount,
            Account destinationAccount,
            BankTransaction transaction,
            LedgerEntry creditEntry,
            LedgerEntry destinationEntry
    ) {
        return new CreditAccountPayoutResponse(
                transaction.getReference(),
                creditAccount.getAccountNumber(),
                destinationAccount.getAccountNumber(),
                creditEntry.getAmount(),
                creditEntry.getCurrency(),
                destinationEntry.getAmount(),
                destinationEntry.getCurrency(),
                destinationEntry.getBalanceAfter(),
                creditEntry.getBalanceAfter(),
                transaction.getCreatedAt()
        );
    }
}
