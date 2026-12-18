package com.neobank.neobank.card.credit;

import com.neobank.neobank.card.credit.dto.CreditCardCurrencyTermsResponse;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTermsResponse;
import com.neobank.neobank.card.credit.dto.CreditStatementResponse;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsResponse;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountProperties;
import com.neobank.neobank.creditaccount.CreditStatement;
import com.neobank.neobank.shared.money.CurrencyCode;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;

@UtilityClass
public class CreditCardMapper {
    public static CreditCardTermsResponse toTermsResponse(CreditAccountProperties properties) {
        return new CreditCardTermsResponse(
                properties.minimumPaymentPercent(),
                properties.paymentDueDays(),
                Arrays.stream(CurrencyCode.values())
                        .map(currency -> new CreditCardCurrencyTermsResponse(
                                currency,
                                properties.getDefaultCreditLimit(currency),
                                properties.getDefaultAnnualInterestRate(currency),
                                properties.getMinimumPaymentFloor(currency),
                                properties.getLateFee(currency)
                        ))
                        .toList()
        );
    }

    public static CreditCardRetrieveResponse toRetrieveResponse(CreditCard creditCard, BigDecimal spentToday) {
        CreditAccount creditAccount = creditCard.getCreditAccount();
        CardSpendingLimits limits = creditCard.getSpendingLimits();

        return new CreditCardRetrieveResponse(
                creditCard.getCardReference(),
                creditCard.getLastFourDigits(),
                creditCard.getStatus(),
                creditCard.getExpirationYearMonth(),
                creditAccount.getAccountNumber(),
                creditAccount.getCreditLimit(),
                creditAccount.getLedgerAccount().getBalance(),
                creditAccount.getAvailableCredit(),
                creditAccount.getAnnualInterestRate(),
                creditAccount.getNextStatementDate(),
                creditAccount.getCurrency(),
                new CardSpendingLimitsResponse(
                        limits.getPerTransactionLimit(),
                        limits.getDailyLimit(),
                        spentToday,
                        creditAccount.getCurrency()
                )
        );
    }

    public static CreditStatementResponse toStatementResponse(CreditStatement statement, BigDecimal paymentsTowardStatement, LocalDate today) {
        return new CreditStatementResponse(
                statement.getStatementReference(),
                statement.getPeriodStart(),
                statement.getStatementDate(),
                statement.getDueDate(),
                statement.getOpeningBalance(),
                statement.getClosingBalance(),
                statement.getAverageDailyBalance(),
                statement.getInterestCharged(),
                statement.getMinimumPayment(),
                statement.getLateFeeCharged(),
                statement.getCreditAccount().getCurrency(),
                paymentsTowardStatement,
                statement.getPaymentOutcome(paymentsTowardStatement, today)
        );
    }
}
