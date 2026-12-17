package com.neobank.neobank.card.credit;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.card.credit.dto.CreditAccountClosingResponse;
import com.neobank.neobank.card.credit.dto.CreditCardCurrencyTermsResponse;
import com.neobank.neobank.card.credit.dto.CreditCardIssueResponse;
import com.neobank.neobank.card.credit.dto.CreditCardPayoutResponse;
import com.neobank.neobank.card.credit.dto.CreditCardRepaymentResponse;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.credit.dto.CreditCardTermsResponse;
import com.neobank.neobank.card.credit.dto.CreditStatementResponse;
import com.neobank.neobank.card.limit.CardSpendingLimits;
import com.neobank.neobank.card.limit.dto.CardSpendingLimitsResponse;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditAccountProperties;
import com.neobank.neobank.creditaccount.CreditStatement;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.LedgerEntry;
import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.util.Arrays;

@UtilityClass
public class CreditCardMapper {
    public static CreditCardIssueResponse toIssueResponse(CreditCard creditCard) {
        CreditAccount creditAccount = creditCard.getCreditAccount();

        return new CreditCardIssueResponse(
                creditCard.getCardReference(),
                creditCard.getExpirationYearMonth(),
                creditCard.getLastFourDigits(),
                creditAccount.getAccountNumber(),
                creditAccount.getCreditLimit(),
                creditAccount.getCurrency()
        );
    }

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

    public static CreditStatementResponse toStatementResponse(CreditStatement statement) {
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
                statement.getCreditAccount().getCurrency()
        );
    }

    public static CreditCardRepaymentResponse toRepaymentResponse(
            CreditCard creditCard,
            Account sourceAccount,
            BankTransaction transaction,
            LedgerEntry sourceEntry,
            LedgerEntry creditEntry
    ) {
        return new CreditCardRepaymentResponse(
                transaction.getReference(),
                creditCard.getCardReference(),
                creditCard.getCreditAccount().getAccountNumber(),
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
            CreditCard creditCard,
            Account payoffAccount,
            CreditStatement closingStatement
    ) {
        return new CreditAccountClosingResponse(
                creditCard.getCardReference(),
                creditCard.getCreditAccount().getAccountNumber(),
                payoffAccount.getAccountNumber(),
                closingStatement.getStatementReference(),
                closingStatement.getInterestCharged(),
                creditCard.getCreditAccount().getCurrency(),
                closingStatement.getCreatedAt()
        );
    }

    public static CreditCardPayoutResponse toPayoutResponse(
            CreditCard creditCard,
            Account destinationAccount,
            BankTransaction transaction,
            LedgerEntry cardEntry,
            LedgerEntry destinationEntry
    ) {
        return new CreditCardPayoutResponse(
                transaction.getReference(),
                creditCard.getCardReference(),
                creditCard.getCreditAccount().getAccountNumber(),
                destinationAccount.getAccountNumber(),
                cardEntry.getAmount(),
                cardEntry.getCurrency(),
                destinationEntry.getAmount(),
                destinationEntry.getCurrency(),
                destinationEntry.getBalanceAfter(),
                cardEntry.getBalanceAfter(),
                transaction.getCreatedAt()
        );
    }
}
