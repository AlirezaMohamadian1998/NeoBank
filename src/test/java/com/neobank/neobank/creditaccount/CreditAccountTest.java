package com.neobank.neobank.creditaccount;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.CreditLimitExceededException;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreditAccountTest {

    private static final String ACCOUNT_NUMBER = "55".repeat(7);

    private static final String LEDGER_REFERENCE = "5".repeat(32);

    private static final Instant CLOSED_AT = Instant.parse("2026-06-15T14:30:00Z");

    private final Customer customer = Customer.createNew("customer@example.com", "{bcrypt}password-hash", "Ada Lovelace");

    @Test
    void createNewPreservesValuesAndNormalizesLimit() {
        CreditAccount creditAccount = CreditAccount.createNew(
                ACCOUNT_NUMBER,
                LEDGER_REFERENCE,
                customer,
                CurrencyCode.TRY,
                new BigDecimal("1000"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        );

        assertThat(creditAccount.getAccountNumber()).isEqualTo(ACCOUNT_NUMBER);
        assertThat(creditAccount.getCustomer()).isSameAs(customer);
        assertThat(creditAccount.getCreditLimit()).isEqualTo(new BigDecimal("1000.00"));
        assertThat(creditAccount.getCurrency()).isEqualTo(CurrencyCode.TRY);
        assertThat(creditAccount.getAvailableCredit()).isEqualByComparingTo("1000.00");
    }

    @Test
    void createNewCreatesAnActiveAssetLedgerWithNoMinimumAndTheCreditLimitAsMaximum() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));

        LedgerAccount ledgerAccount = creditAccount.getLedgerAccount();

        assertThat(ledgerAccount.getLedgerReference()).isEqualTo(LEDGER_REFERENCE);
        assertThat(ledgerAccount.getType()).isEqualTo(LedgerAccountType.ASSET);
        assertThat(ledgerAccount.getCurrency()).isEqualTo(CurrencyCode.TRY);
        assertThat(ledgerAccount.getMinBalance()).isNull();
        assertThat(ledgerAccount.getMaxBalance()).isEqualByComparingTo("1000.00");
        assertThat(ledgerAccount.getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo("0.00");
    }

    @ParameterizedTest
    @MethodSource("invalidAccountNumbers")
    void createNewRejectsInvalidAccountNumber(String accountNumber) {
        assertThatThrownBy(() -> CreditAccount.createNew(
                accountNumber,
                LEDGER_REFERENCE,
                customer,
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account number must be exactly 14 numeric characters");
    }

    @Test
    void createNewRejectsNullCustomer() {
        assertThatThrownBy(() -> CreditAccount.createNew(
                ACCOUNT_NUMBER,
                LEDGER_REFERENCE,
                null,
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Customer cannot be null");
    }

    @Test
    void createNewRejectsInvalidLedgerReference() {
        assertThatThrownBy(() -> CreditAccount.createNew(
                ACCOUNT_NUMBER,
                "not-a-reference",
                customer,
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Ledger reference must be exactly 32 hexadecimal characters");
    }

    @Test
    void createNewRejectsNullCurrency() {
        assertThatThrownBy(() -> CreditAccount.createNew(
                ACCOUNT_NUMBER,
                LEDGER_REFERENCE,
                customer,
                null,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Currency cannot be null");
    }

    @ParameterizedTest
    @MethodSource("invalidCreditLimits")
    void createNewRejectsInvalidCreditLimit(BigDecimal creditLimit, String message) {
        assertThatThrownBy(() -> creditAccount(creditLimit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void creditLedgerAcceptsSpendingUpToTheLimit() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("600.00"));

        creditAccount.getLedgerAccount().ensureCanSpend(new BigDecimal("400.00"));

        assertThat(creditAccount.getAvailableCredit()).isEqualByComparingTo("400.00");
    }

    @Test
    void creditLedgerRejectsSpendingOneCentOverTheLimit() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("600.00"));

        assertThatThrownBy(() -> creditAccount.getLedgerAccount().ensureCanSpend(new BigDecimal("400.01")))
                .isInstanceOf(CreditLimitExceededException.class)
                .hasMessage("Amount exceeds the available credit of 400.00");
    }

    @Test
    void holdsReduceTheAvailableCredit() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("600.00"));
        creditAccount.getLedgerAccount().hold(new BigDecimal("150.00"));

        assertThat(creditAccount.getAvailableCredit()).isEqualByComparingTo("250.00");
    }

    @Test
    void ensureNothingOnHoldRejectsAnAccountWithHolds() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.ensureNothingOnHold();

        creditAccount.getLedgerAccount().hold(new BigDecimal("0.01"));

        assertThatThrownBy(creditAccount::ensureNothingOnHold)
                .isInstanceOf(CreditAccountHasHoldsException.class)
                .hasMessage("Credit cards can't be closed while card payments are on hold");
    }

    @Test
    void creditBalanceMakesAvailableCreditExceedTheLimit() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().credit(new BigDecimal("150.00"));

        assertThat(creditAccount.getLedgerAccount().getBalance()).isEqualByComparingTo("-150.00");
        assertThat(creditAccount.getAvailableCredit()).isEqualByComparingTo("1150.00");

        creditAccount.getLedgerAccount().ensureCanSpend(new BigDecimal("1150.00"));
    }

    @Test
    void ensureWithinOutstandingBalanceAcceptsTheFullBalance() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("600.00"));

        creditAccount.ensureWithinOutstandingBalance(new BigDecimal("600.00"));
    }

    @Test
    void ensureWithinOutstandingBalanceRejectsAmountOneCentOverTheBalance() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("600.00"));

        assertThatThrownBy(() -> creditAccount.ensureWithinOutstandingBalance(new BigDecimal("600.01")))
                .isInstanceOf(RepaymentExceedsBalanceException.class)
                .hasMessage("Repayment exceeds the outstanding balance of 600.00");
    }

    @Test
    void ensureWithinOutstandingBalanceRejectsAnyAmountWhenThereIsACreditBalance() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().credit(new BigDecimal("150.00"));

        assertThatThrownBy(() -> creditAccount.ensureWithinOutstandingBalance(new BigDecimal("0.01")))
                .isInstanceOf(RepaymentExceedsBalanceException.class)
                .hasMessage("Repayment exceeds the outstanding balance of 0.00");
    }

    @Test
    void ensureWithinOutstandingBalanceRejectsNullAmount() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));

        assertThatThrownBy(() -> creditAccount.ensureWithinOutstandingBalance(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Amount must not be null");
    }

    @Test
    void closeClosesTheLedgerAndRemembersThePayoffAccount() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        Account payoffAccount = payoffAccount();

        creditAccount.close(payoffAccount, CLOSED_AT);

        assertThat(creditAccount.isClosed()).isTrue();
        assertThat(creditAccount.getClosedAt()).isEqualTo(CLOSED_AT);
        assertThat(creditAccount.getLedgerAccount().getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
        assertThat(creditAccount.getPayoffAccount()).isSameAs(payoffAccount);
    }

    @Test
    void newAccountIsOpen() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));

        assertThat(creditAccount.isClosed()).isFalse();
        assertThat(creditAccount.getClosedAt()).isNull();
        creditAccount.ensureOpen();
    }

    @Test
    void closeRejectsANonZeroBalance() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("0.01"));

        assertThatThrownBy(() -> creditAccount.close(payoffAccount(), CLOSED_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ledger account cannot be closed with a non-zero balance");
        assertThat(creditAccount.isClosed()).isFalse();
        assertThat(creditAccount.getPayoffAccount()).isNull();
    }

    @Test
    void closeRejectsNullPayoffAccount() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));

        assertThatThrownBy(() -> creditAccount.close(null, CLOSED_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Payoff account cannot be null");
    }

    @Test
    void closedAccountRejectsClosingAgainAndEnsureOpen() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.close(payoffAccount(), CLOSED_AT);

        assertThatThrownBy(() -> creditAccount.close(payoffAccount(), CLOSED_AT))
                .isInstanceOf(CreditAccountClosedException.class)
                .hasMessage("Credit account is closed");
        assertThatThrownBy(creditAccount::ensureOpen)
                .isInstanceOf(CreditAccountClosedException.class)
                .hasMessage("Credit account is closed");
    }

    private static Stream<String> invalidAccountNumbers() {
        return Stream.of(null, "", "1234567890123", "123456789012345", "1234567890123a");
    }

    @ParameterizedTest
    @CsvSource({"0.25, 0.2500", "0, 0.0000"})
    void createNewNormalizesAnnualInterestRateToFourDecimals(BigDecimal annualInterestRate, BigDecimal expected) {
        CreditAccount creditAccount = creditAccount(annualInterestRate, LocalDate.of(2026, 1, 15));

        assertThat(creditAccount.getAnnualInterestRate()).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("invalidAnnualInterestRates")
    void createNewRejectsInvalidAnnualInterestRate(BigDecimal annualInterestRate, String message) {
        assertThatThrownBy(() -> creditAccount(annualInterestRate, LocalDate.of(2026, 1, 15)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void createNewRejectsNullOpeningDate() {
        assertThatThrownBy(() -> creditAccount(new BigDecimal("0.2499"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Opening date cannot be null");
    }

    @ParameterizedTest
    @MethodSource("firstStatementDates")
    void createNewSetsFirstStatementDateOneMonthAfterOpeningCappedAtDay28(LocalDate openedOn, LocalDate expectedStatementDate) {
        CreditAccount creditAccount = creditAccount(new BigDecimal("0.2499"), openedOn);

        assertThat(creditAccount.getNextStatementDate()).isEqualTo(expectedStatementDate);
    }

    @Test
    void advanceStatementDateMovesOneMonthAndKeepsTheDay() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("0.2499"), LocalDate.of(2026, 1, 31));

        creditAccount.advanceStatementDate();
        creditAccount.advanceStatementDate();

        assertThat(creditAccount.getNextStatementDate()).isEqualTo(LocalDate.of(2026, 4, 28));
    }

    @Test
    void theCreditLimitCanBeLoweredDownToWhatIsOwedAndOnHold() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("300.00"));
        creditAccount.getLedgerAccount().hold(new BigDecimal("200.00"));

        creditAccount.lowerCreditLimit(new BigDecimal("500.00"));

        assertThat(creditAccount.getCreditLimit()).isEqualByComparingTo("500.00");
        assertThat(creditAccount.getAvailableCredit()).isEqualByComparingTo("0.00");
    }

    @Test
    void theCreditLimitCannotBeLoweredBelowWhatIsOwedAndOnHold() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().debit(new BigDecimal("300.00"));
        creditAccount.getLedgerAccount().hold(new BigDecimal("200.00"));

        assertThatThrownBy(() -> creditAccount.lowerCreditLimit(new BigDecimal("499.99")))
                .isInstanceOf(CreditLimitBelowUsedCreditException.class)
                .hasMessage("The credit limit can't be below the 500.00 owed and on hold");
        assertThat(creditAccount.getCreditLimit()).isEqualByComparingTo("1000.00");
    }

    @Test
    void aCreditBalanceLetsTheLimitGoBelowWhatIsOnHold() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.getLedgerAccount().credit(new BigDecimal("100.00"));
        creditAccount.getLedgerAccount().hold(new BigDecimal("150.00"));

        creditAccount.lowerCreditLimit(new BigDecimal("50.00"));

        assertThat(creditAccount.getAvailableCredit()).isEqualByComparingTo("0.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000.00", "1000.01"})
    void loweringNeedsALimitBelowTheCurrentOne(String creditLimit) {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));

        assertThatThrownBy(() -> creditAccount.lowerCreditLimit(new BigDecimal(creditLimit)))
                .isInstanceOf(InvalidCreditLimitReductionException.class)
                .hasMessage("The credit limit must be below the current limit of 1000.00");
    }

    @Test
    void aClosedCreditAccountsLimitCannotBeLowered() {
        CreditAccount creditAccount = creditAccount(new BigDecimal("1000.00"));
        creditAccount.close(payoffAccount(), CLOSED_AT);

        assertThatThrownBy(() -> creditAccount.lowerCreditLimit(new BigDecimal("500.00")))
                .isInstanceOf(CreditAccountClosedException.class);
    }

    private static Stream<Arguments> invalidAnnualInterestRates() {
        return Stream.of(
                Arguments.of(null, "Annual interest rate cannot be null"),
                Arguments.of(new BigDecimal("-0.0001"), "Annual interest rate must be at least 0 and less than 1"),
                Arguments.of(BigDecimal.ONE, "Annual interest rate must be at least 0 and less than 1"),
                Arguments.of(new BigDecimal("0.12345"), "Annual interest rate must not have more than 4 decimal places")
        );
    }

    private static Stream<Arguments> firstStatementDates() {
        return Stream.of(
                Arguments.of(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1)),
                Arguments.of(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 15)),
                Arguments.of(LocalDate.of(2026, 1, 28), LocalDate.of(2026, 2, 28)),
                Arguments.of(LocalDate.of(2026, 1, 29), LocalDate.of(2026, 2, 28)),
                Arguments.of(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28)),
                Arguments.of(LocalDate.of(2026, 12, 20), LocalDate.of(2027, 1, 20))
        );
    }

    private static Stream<Arguments> invalidCreditLimits() {
        return Stream.of(
                Arguments.of(null, "Credit limit cannot be null"),
                Arguments.of(BigDecimal.ZERO, "Credit limit must be greater than zero"),
                Arguments.of(new BigDecimal("-1.00"), "Credit limit must be greater than zero"),
                Arguments.of(new BigDecimal("10.001"), "Credit limit must not have more than 2 decimal places")
        );
    }

    private Account payoffAccount() {
        return Account.createNew(
                "12345678900987",
                "7".repeat(32),
                "Private Account",
                AccountType.CURRENT,
                customer,
                CurrencyCode.TRY
        );
    }

    private CreditAccount creditAccount(BigDecimal creditLimit) {
        return CreditAccount.createNew(ACCOUNT_NUMBER, LEDGER_REFERENCE, customer, CurrencyCode.TRY, creditLimit, new BigDecimal("0.2499"), LocalDate.of(2026, 1, 15));
    }

    private CreditAccount creditAccount(BigDecimal annualInterestRate, LocalDate openedOn) {
        return CreditAccount.createNew(
                ACCOUNT_NUMBER,
                LEDGER_REFERENCE,
                customer,
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                annualInterestRate,
                openedOn
        );
    }
}
