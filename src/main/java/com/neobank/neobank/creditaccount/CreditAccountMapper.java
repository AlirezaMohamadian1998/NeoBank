package com.neobank.neobank.creditaccount;

import com.neobank.neobank.card.credit.CreditCard;
import com.neobank.neobank.creditaccount.dto.CreditAccountCardResponse;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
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
}
