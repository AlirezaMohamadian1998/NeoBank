package com.neobank.neobank.creditaccount.statement;

import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreditStatementTest {

    private static final String STATEMENT_REFERENCE = "a".repeat(32);

    private static final LocalDate PERIOD_START = LocalDate.of(2026, 1, 15);

    private static final LocalDate STATEMENT_DATE = LocalDate.of(2026, 2, 15);

    private static final LocalDate DUE_DATE = LocalDate.of(2026, 3, 12);

    private final CreditAccount creditAccount = CreditAccount.createNew(
            "55".repeat(7),
            "5".repeat(32),
            Customer.createNew("customer@example.com", "{bcrypt}password-hash", "Ada Lovelace"),
            CurrencyCode.TRY,
            new BigDecimal("1000.00"),
            new BigDecimal("0.2499"),
            PERIOD_START
    );

    @Test
    void createNewPreservesValuesAndNormalizesAmounts() {
        BankTransaction interestTransaction = interestTransaction("12.30");

        CreditStatement statement = CreditStatement.createNew(
                STATEMENT_REFERENCE,
                creditAccount,
                PERIOD_START,
                STATEMENT_DATE,
                DUE_DATE,
                new BigDecimal("100"),
                new BigDecimal("612.3"),
                new BigDecimal("450"),
                new BigDecimal("12.3"),
                new BigDecimal("25"),
                interestTransaction
        );

        assertThat(statement.getStatementReference()).isEqualTo(STATEMENT_REFERENCE);
        assertThat(statement.getCreditAccount()).isSameAs(creditAccount);
        assertThat(statement.getPeriodStart()).isEqualTo(PERIOD_START);
        assertThat(statement.getStatementDate()).isEqualTo(STATEMENT_DATE);
        assertThat(statement.getDueDate()).isEqualTo(DUE_DATE);
        assertThat(statement.getOpeningBalance()).isEqualTo(new BigDecimal("100.00"));
        assertThat(statement.getClosingBalance()).isEqualTo(new BigDecimal("612.30"));
        assertThat(statement.getAverageDailyBalance()).isEqualTo(new BigDecimal("450.00"));
        assertThat(statement.getInterestCharged()).isEqualTo(new BigDecimal("12.30"));
        assertThat(statement.getMinimumPayment()).isEqualTo(new BigDecimal("25.00"));
        assertThat(statement.getInterestTransaction()).isSameAs(interestTransaction);
    }

    @Test
    void createNewAllowsNoInterestWithoutTransaction() {
        CreditStatement statement = statement(new BigDecimal("0.00"), null);

        assertThat(statement.getInterestCharged()).isEqualTo(new BigDecimal("0.00"));
        assertThat(statement.getInterestTransaction()).isNull();
    }

    @Test
    void createNewAllowsACreditBalanceWithZeroMinimumPayment() {
        CreditStatement statement = CreditStatement.createNew(
                STATEMENT_REFERENCE, creditAccount, PERIOD_START, STATEMENT_DATE, DUE_DATE,
                new BigDecimal("0.00"), new BigDecimal("-30.00"), new BigDecimal("0.00"),
                new BigDecimal("0.00"), new BigDecimal("0.00"), null
        );

        assertThat(statement.getClosingBalance()).isEqualTo(new BigDecimal("-30.00"));
        assertThat(statement.getMinimumPayment()).isEqualTo(new BigDecimal("0.00"));
    }

    @ParameterizedTest
    @CsvSource({
            "600.00, 0.00,   2026-03-12, OPEN",
            "600.00, 600.00, 2026-03-12, PAID_IN_FULL",
            "600.00, 599.99, 2026-03-12, OPEN",
            "600.00, 600.00, 2026-03-13, PAID_IN_FULL",
            "600.00, 650.00, 2026-03-13, PAID_IN_FULL",
            "600.00, 599.99, 2026-03-13, PARTIALLY_PAID",
            "600.00, 25.00,  2026-03-13, PARTIALLY_PAID",
            "600.00, 24.99,  2026-03-13, MISSED",
            "600.00, 0.00,   2026-03-13, MISSED",
            "0.00,   0.00,   2026-02-20, PAID_IN_FULL",
            "-30.00, 0.00,   2026-03-13, PAID_IN_FULL"
    })
    void thePaymentOutcomeComparesWhatWasRepaidByTheDueDateWithTheBalanceAndTheMinimum(
            BigDecimal closingBalance,
            BigDecimal paymentsTowardStatement,
            LocalDate today,
            StatementPaymentOutcome outcome
    ) {
        CreditStatement statement = CreditStatement.createNew(
                STATEMENT_REFERENCE, creditAccount, PERIOD_START, STATEMENT_DATE, DUE_DATE,
                new BigDecimal("0.00"), closingBalance, new BigDecimal("0.00"),
                new BigDecimal("0.00"), closingBalance.signum() > 0 ? new BigDecimal("25.00") : new BigDecimal("0.00"), null
        );

        assertThat(statement.getPaymentOutcome(paymentsTowardStatement, today)).isEqualTo(outcome);
    }

    @Test
    void createNewRejectsInvalidReference() {
        assertThatThrownBy(() -> CreditStatement.createNew(
                "not-a-reference", creditAccount, PERIOD_START, STATEMENT_DATE, DUE_DATE,
                new BigDecimal("0.00"), new BigDecimal("100.00"), new BigDecimal("50.00"),
                new BigDecimal("0.00"), new BigDecimal("25.00"), null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Statement reference must be exactly 32 hexadecimal characters");
    }

    @Test
    void createNewRejectsPeriodStartOnStatementDate() {
        assertThatThrownBy(() -> CreditStatement.createNew(
                STATEMENT_REFERENCE, creditAccount, STATEMENT_DATE, STATEMENT_DATE, DUE_DATE,
                new BigDecimal("0.00"), new BigDecimal("100.00"), new BigDecimal("50.00"),
                new BigDecimal("0.00"), new BigDecimal("25.00"), null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Period start must be before the statement date");
    }

    @Test
    void createNewRejectsDueDateOnStatementDate() {
        assertThatThrownBy(() -> CreditStatement.createNew(
                STATEMENT_REFERENCE, creditAccount, PERIOD_START, STATEMENT_DATE, STATEMENT_DATE,
                new BigDecimal("0.00"), new BigDecimal("100.00"), new BigDecimal("50.00"),
                new BigDecimal("0.00"), new BigDecimal("25.00"), null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Due date must be after the statement date");
    }

    @ParameterizedTest
    @CsvSource({
            "-1.00, Interest charged cannot be negative",
            "1.001, Interest charged must not have more than 2 decimal places"
    })
    void createNewRejectsInvalidInterest(BigDecimal interest, String message) {
        assertThatThrownBy(() -> statement(interest, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void createNewRejectsMinimumPaymentAboveClosingBalance() {
        assertThatThrownBy(() -> CreditStatement.createNew(
                STATEMENT_REFERENCE, creditAccount, PERIOD_START, STATEMENT_DATE, DUE_DATE,
                new BigDecimal("0.00"), new BigDecimal("10.00"), new BigDecimal("5.00"),
                new BigDecimal("0.00"), new BigDecimal("10.01"), null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Minimum payment cannot exceed the closing balance");
    }

    @Test
    void createNewRejectsInterestWithoutTransaction() {
        assertThatThrownBy(() -> statement(new BigDecimal("5.00"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An interest transaction is required exactly when interest is charged");
    }

    @Test
    void createNewRejectsTransactionWithoutInterest() {
        assertThatThrownBy(() -> statement(new BigDecimal("0.00"), interestTransaction("5.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An interest transaction is required exactly when interest is charged");
    }

    @Test
    void createNewRejectsTransactionOfAnotherType() {
        BankTransaction purchase = BankTransaction.createNew(
                new BigDecimal("5.00"), CurrencyCode.TRY, TransactionType.CARD_PURCHASE, "c".repeat(32), null
        );

        assertThatThrownBy(() -> statement(new BigDecimal("5.00"), purchase))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Interest transaction must be of type CREDIT_CARD_INTEREST");
    }

    @Test
    void chargeLateFeeLinksTheTransaction() {
        CreditStatement statement = statement(new BigDecimal("0.00"), null);
        BankTransaction lateFee = lateFeeTransaction("25.00");

        statement.chargeLateFee(lateFee);

        assertThat(statement.getLateFeeTransaction()).isSameAs(lateFee);
        assertThat(statement.getLateFeeCharged()).isEqualTo(new BigDecimal("25.00"));
    }

    @Test
    void lateFeeChargedIsZeroWithoutALateFee() {
        assertThat(statement(new BigDecimal("0.00"), null).getLateFeeCharged()).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void chargeLateFeeRejectsASecondFee() {
        CreditStatement statement = statement(new BigDecimal("0.00"), null);
        statement.chargeLateFee(lateFeeTransaction("25.00"));

        assertThatThrownBy(() -> statement.chargeLateFee(lateFeeTransaction("25.00")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A late fee was already charged for this statement");
    }

    @Test
    void chargeLateFeeRejectsTransactionOfAnotherType() {
        CreditStatement statement = statement(new BigDecimal("0.00"), null);

        assertThatThrownBy(() -> statement.chargeLateFee(interestTransaction("25.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Late fee transaction must be of type CREDIT_CARD_LATE_FEE");
    }

    @Test
    void chargeLateFeeRejectsFeeAboveMinimumPayment() {
        CreditStatement statement = statement(new BigDecimal("0.00"), null);

        assertThatThrownBy(() -> statement.chargeLateFee(lateFeeTransaction("25.01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Late fee cannot exceed the minimum payment");
    }

    private CreditStatement statement(BigDecimal interestCharged, BankTransaction interestTransaction) {
        return CreditStatement.createNew(
                STATEMENT_REFERENCE,
                creditAccount,
                PERIOD_START,
                STATEMENT_DATE,
                DUE_DATE,
                new BigDecimal("0.00"),
                new BigDecimal("100.00"),
                new BigDecimal("50.00"),
                interestCharged,
                new BigDecimal("25.00"),
                interestTransaction
        );
    }

    private static BankTransaction interestTransaction(String amount) {
        return BankTransaction.createNew(
                new BigDecimal(amount), CurrencyCode.TRY, TransactionType.CREDIT_CARD_INTEREST, "b".repeat(32), null
        );
    }

    private static BankTransaction lateFeeTransaction(String amount) {
        return BankTransaction.createNew(
                new BigDecimal(amount), CurrencyCode.TRY, TransactionType.CREDIT_CARD_LATE_FEE, "d".repeat(32), null
        );
    }
}
