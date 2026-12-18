package com.neobank.neobank.ledger;

import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerAccountTest {

    private static final Instant CLOSED_AT = Instant.parse("2026-06-15T14:30:00Z");

    private LedgerAccount ledgerAccount;

    @BeforeEach
    void setUp() {
        ledgerAccount = LedgerAccount.createNew(
                "0123456789abcdef0123456789abcdef",
                LedgerAccountType.LIABILITY,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );
    }

    @Test
    void liabilityCreditIncreasesAndReturnsBalance() {
        BigDecimal result = ledgerAccount.credit(new BigDecimal("125.50"));

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("125.50"));

        assertThat(result)
                .isEqualByComparingTo(new BigDecimal("125.50"));
    }

    @Test
    void creditAccumulatesBalance() {
        ledgerAccount.credit(new BigDecimal("10.25"));

        BigDecimal result =
                ledgerAccount.credit(new BigDecimal("2.75"));

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("13.00"));

        assertThat(result)
                .isEqualByComparingTo(new BigDecimal("13.00"));
    }

    @Test
    void creditAcceptsInsignificantTrailingZeros() {
        ledgerAccount.credit(new BigDecimal("10.000"));

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("10.00"));

        assertThat(ledgerAccount.getBalance().scale())
                .isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({
            ", Amount must not be null",
            "0, Amount must be greater than zero",
            "-10.00, Amount must be greater than zero",
            "10.001, Amount must not have more than 2 decimal places"
    })
    void creditRejectsInvalidAmount(BigDecimal amount, String message) {
        assertThatThrownBy(() -> ledgerAccount.credit(amount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void liabilityDebitDecreasesAndReturnsBalance() {
        ledgerAccount.credit(new BigDecimal("100.00"));

        BigDecimal result =
                ledgerAccount.debit(new BigDecimal("50.00"));

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("50.00"));

        assertThat(result)
                .isEqualByComparingTo(new BigDecimal("50.00"));
    }

    @Test
    void debitCanReduceBalanceToZero() {
        ledgerAccount.credit(new BigDecimal("100.00"));

        BigDecimal result =
                ledgerAccount.debit(new BigDecimal("100.00"));

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));

        assertThat(result)
                .isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @ParameterizedTest
    @CsvSource({
            ", Amount must not be null",
            "0, Amount must be greater than zero",
            "-10.00, Amount must be greater than zero",
            "10.001, Amount must not have more than 2 decimal places"
    })
    void debitRejectsInvalidAmount(BigDecimal amount, String message) {
        ledgerAccount.credit(new BigDecimal("100.00"));

        assertThatThrownBy(() -> ledgerAccount.debit(amount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    void debitThrowsInsufficientFundsExceptionWhenBalanceIsTooLow() {
        ledgerAccount.credit(new BigDecimal("100.00"));

        assertThatThrownBy(() -> ledgerAccount.debit(new BigDecimal("100.01")))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient funds");

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    void assetDebitIncreasesBalance() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "11111111111111111111111111111111",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        assetAccount.debit(new BigDecimal("100.00"));

        assertThat(assetAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    void assetCreditDecreasesBalance() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "22222222222222222222222222222222",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        assetAccount.debit(new BigDecimal("100.00"));
        assetAccount.credit(new BigDecimal("40.00"));

        assertThat(assetAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("60.00"));
    }

    @Test
    void closedAccountRejectsDebit() {
        ledgerAccount.close(CLOSED_AT);

        assertThatThrownBy(() -> ledgerAccount.debit(new BigDecimal("10.00")))
                .isInstanceOf(AccountClosedException.class)
                .hasMessage("Account is closed");

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void closedAccountRejectsCredit() {
        ledgerAccount.close(CLOSED_AT);

        assertThatThrownBy(() -> ledgerAccount.credit(new BigDecimal("10.00")))
                .isInstanceOf(AccountClosedException.class)
                .hasMessage("Account is closed");

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void zeroBalanceAccountCanClose() {
        ledgerAccount.close(CLOSED_AT);

        assertThat(ledgerAccount.getStatus())
                .isEqualTo(LedgerAccountStatus.CLOSED);
        assertThat(ledgerAccount.getClosedAt())
                .isEqualTo(CLOSED_AT);
    }

    @Test
    void closingRejectsNullTimestamp() {
        assertThatThrownBy(() -> ledgerAccount.close(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Closing time cannot be null");

        assertThat(ledgerAccount.getStatus())
                .isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(ledgerAccount.getClosedAt())
                .isNull();
    }

    @Test
    void nonZeroBalanceAccountCannotClose() {
        ledgerAccount.credit(new BigDecimal("100.00"));

        assertThatThrownBy(() -> ledgerAccount.close(CLOSED_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ledger account cannot be closed with a non-zero balance");

        assertThat(ledgerAccount.getStatus())
                .isEqualTo(LedgerAccountStatus.ACTIVE);

        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    void newAccountStartsActive() {
        assertThat(ledgerAccount.getStatus())
                .isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void newAccountStartsWithZeroBalance() {
        assertThat(ledgerAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));

        assertThat(ledgerAccount.getBalance().scale())
                .isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({
            ", Ledger reference cannot be null",
            "'', Ledger reference must be exactly 32 hexadecimal characters",
            "0123456789abcdef0123456789abcde, Ledger reference must be exactly 32 hexadecimal characters",
            "0123456789abcdef0123456789abcdef0, Ledger reference must be exactly 32 hexadecimal characters",
            "0123456789abcdef0123456789abcdeg, Ledger reference must be exactly 32 hexadecimal characters"
    })
    void createNewRejectsInvalidReference(String reference, String message) {
        assertThatThrownBy(() -> LedgerAccount.createNew(
                reference,
                LedgerAccountType.LIABILITY,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void createNewRejectsNullLedgerAccountType() {
        assertThatThrownBy(() -> LedgerAccount.createNew(
                "0123456789abcdef0123456789abcdef",
                null,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Ledger account type cannot be null");
    }

    @Test
    void createNewRejectsNullCurrency() {
        assertThatThrownBy(() -> LedgerAccount.createNew(
                "0123456789abcdef0123456789abcdef",
                LedgerAccountType.LIABILITY,
                null,
                BigDecimal.ZERO,
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Currency cannot be null");
    }

    @Test
    void createNewPreservesReferenceTypeAndCurrency() {
        String reference = "0123456789abcdef0123456789abcdef";

        LedgerAccount result = LedgerAccount.createNew(
                reference,
                LedgerAccountType.LIABILITY,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        assertThat(result.getLedgerReference())
                .isEqualTo(reference);

        assertThat(result.getType())
                .isEqualTo(LedgerAccountType.LIABILITY);

        assertThat(result.getCurrency())
                .isEqualTo(CurrencyCode.TRY);
    }

    @Test
    void assetCreditBelowZeroThrowsAndLeavesBalanceUnchanged() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        assertThat(assetAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));

        assertThatThrownBy(
                () -> assetAccount.credit(new BigDecimal("1.00"))
        )
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient funds");

        assertThat(assetAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void newAccountHasAZeroMinimumAndNoMaximumBalance() {
        assertThat(ledgerAccount.getMinBalance()).isEqualByComparingTo(new BigDecimal("0.00"));
        assertThat(ledgerAccount.getMaxBalance()).isNull();
    }

    @Test
    void createNewSetsBoundsAndKeepsDefaults() {
        LedgerAccount result = LedgerAccount.createNew(
                "0123456789abcdef0123456789abcdef",
                LedgerAccountType.ASSET,
                CurrencyCode.USD,
                null,
                new BigDecimal("1000")
        );

        assertThat(result.getMinBalance()).isNull();
        assertThat(result.getMaxBalance()).isEqualByComparingTo(new BigDecimal("1000.00"));
        assertThat(result.getMaxBalance().scale()).isEqualTo(2);
        assertThat(result.getType()).isEqualTo(LedgerAccountType.ASSET);
        assertThat(result.getCurrency()).isEqualTo(CurrencyCode.USD);
        assertThat(result.getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(result.getBalance()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void assetCreditBelowZeroIsAllowedWithoutAMinimumBalance() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                null
        );

        assetAccount.debit(new BigDecimal("30.00"));

        BigDecimal balance = assetAccount.credit(new BigDecimal("100.00"));

        assertThat(balance).isEqualByComparingTo(new BigDecimal("-70.00"));
        assertThat(assetAccount.getBalance()).isEqualByComparingTo(new BigDecimal("-70.00"));
    }

    @Test
    void negativeBalanceGoesBackUpWithDebits() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                null
        );

        assetAccount.credit(new BigDecimal("50.00"));
        assetAccount.debit(new BigDecimal("80.00"));

        assertThat(assetAccount.getBalance()).isEqualByComparingTo(new BigDecimal("30.00"));
    }

    @Test
    void accountWithNegativeBalanceCannotClose() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                null
        );

        assetAccount.credit(new BigDecimal("10.00"));

        assertThatThrownBy(() -> assetAccount.close(CLOSED_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ledger account cannot be closed with a non-zero balance");
    }

    @Test
    void incomeCreditIncreasesBalance() {
        LedgerAccount incomeAccount = LedgerAccount.createNew(
                "33333333333333333333333333333333",
                LedgerAccountType.INCOME,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        BigDecimal result = incomeAccount.credit(new BigDecimal("12.34"));

        assertThat(incomeAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("12.34"));

        assertThat(result)
                .isEqualByComparingTo(new BigDecimal("12.34"));
    }

    @Test
    void expenseDebitIncreasesAndCreditDecreasesBalance() {
        LedgerAccount expenseAccount = LedgerAccount.createNew(
                "55555555555555555555555555555555",
                LedgerAccountType.EXPENSE,
                CurrencyCode.TRY,
                null,
                null
        );

        expenseAccount.debit(new BigDecimal("100.00"));
        BigDecimal result = expenseAccount.credit(new BigDecimal("40.00"));

        assertThat(expenseAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("60.00"));

        assertThat(result)
                .isEqualByComparingTo(new BigDecimal("60.00"));
    }

    @Test
    void incomeDebitDecreasesBalance() {
        LedgerAccount incomeAccount = LedgerAccount.createNew(
                "44444444444444444444444444444444",
                LedgerAccountType.INCOME,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        incomeAccount.credit(new BigDecimal("100.00"));
        BigDecimal result = incomeAccount.debit(new BigDecimal("40.00"));

        assertThat(incomeAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("60.00"));

        assertThat(result)
                .isEqualByComparingTo(new BigDecimal("60.00"));
    }

    @Test
    void incomeDebitBelowZeroThrowsAndLeavesBalanceUnchanged() {
        LedgerAccount incomeAccount = LedgerAccount.createNew(
                "55555555555555555555555555555555",
                LedgerAccountType.INCOME,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        incomeAccount.credit(new BigDecimal("10.00"));

        assertThatThrownBy(() -> incomeAccount.debit(new BigDecimal("10.01")))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(incomeAccount.getBalance())
                .isEqualByComparingTo(new BigDecimal("10.00"));
    }

    @ParameterizedTest
    @CsvSource({
            "0.01, , Minimum balance must not be greater than zero",
            ", 0, Maximum balance must be greater than zero",
            ", -1.00, Maximum balance must be greater than zero",
            ", 10.001, Maximum balance must not have more than 2 decimal places"
    })
    void createNewRejectsInvalidBounds(BigDecimal minBalance, BigDecimal maxBalance, String message) {
        assertThatThrownBy(() -> LedgerAccount.createNew(
                "0123456789abcdef0123456789abcdef",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                minBalance,
                maxBalance
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void debitCanPushAnAssetBalanceOverTheMaximumBalance() {
        LedgerAccount assetAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                new BigDecimal("100.00")
        );

        assetAccount.debit(new BigDecimal("100.00"));
        assetAccount.debit(new BigDecimal("5.00"));

        assertThat(assetAccount.getBalance()).isEqualByComparingTo(new BigDecimal("105.00"));
    }

    @Test
    void liabilityAvailableToSpendIsTheBalanceAboveTheMinimum() {
        ledgerAccount.credit(new BigDecimal("100.00"));

        assertThat(ledgerAccount.getAvailableToSpend()).contains(new BigDecimal("100.00"));

        ledgerAccount.ensureCanSpend(new BigDecimal("100.00"));
    }

    @Test
    void liabilitySpendingOneCentOverTheAvailableAmountIsInsufficientFunds() {
        ledgerAccount.credit(new BigDecimal("100.00"));

        assertThatThrownBy(() -> ledgerAccount.ensureCanSpend(new BigDecimal("100.01")))
                .isInstanceOf(InsufficientFundsException.class);
    }

    @Test
    void assetAvailableToSpendIsTheRoomBelowTheMaximum() {
        LedgerAccount creditLedger = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                new BigDecimal("1000.00")
        );
        creditLedger.debit(new BigDecimal("600.00"));

        assertThat(creditLedger.getAvailableToSpend()).contains(new BigDecimal("400.00"));

        creditLedger.ensureCanSpend(new BigDecimal("400.00"));

        assertThatThrownBy(() -> creditLedger.ensureCanSpend(new BigDecimal("400.01")))
                .isInstanceOf(CreditLimitExceededException.class)
                .hasMessage("Amount exceeds the available credit of 400.00");
    }

    @Test
    void assetOverTheMaximumHasNegativeAvailableToSpend() {
        LedgerAccount creditLedger = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                new BigDecimal("100.00")
        );
        creditLedger.debit(new BigDecimal("105.00"));

        assertThat(creditLedger.getAvailableToSpend()).contains(new BigDecimal("-5.00"));

        assertThatThrownBy(() -> creditLedger.ensureCanSpend(new BigDecimal("0.01")))
                .isInstanceOf(CreditLimitExceededException.class)
                .hasMessage("Amount exceeds the available credit of -5.00");
    }

    @Test
    void spendingIsUnlimitedWhenTheSpendingDirectionHasNoBound() {
        LedgerAccount loanLedger = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );

        assertThat(loanLedger.getAvailableToSpend()).isEmpty();

        loanLedger.ensureCanSpend(new BigDecimal("1000000.00"));
    }

    @ParameterizedTest
    @CsvSource({
            ", Amount must not be null",
            "0, Amount must be greater than zero",
            "10.001, Amount must not have more than 2 decimal places"
    })
    void ensureCanSpendRejectsInvalidAmount(BigDecimal amount, String message) {
        assertThatThrownBy(() -> ledgerAccount.ensureCanSpend(amount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void newAccountStartsWithNothingHeld() {
        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void holdReducesWhatCanBeSpentButNotTheBalance() {
        ledgerAccount.credit(new BigDecimal("100.00"));

        ledgerAccount.hold(new BigDecimal("80.00"));

        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("80.00"));
        assertThat(ledgerAccount.getAvailableToSpend()).contains(new BigDecimal("20.00"));
    }

    @Test
    void holdCanUseExactlyWhatIsLeftToSpend() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("80.00"));

        ledgerAccount.hold(new BigDecimal("20.00"));

        assertThat(ledgerAccount.getAvailableToSpend()).contains(new BigDecimal("0.00"));
    }

    @Test
    void holdOverWhatIsLeftToSpendIsInsufficientFunds() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("80.00"));

        assertThatThrownBy(() -> ledgerAccount.hold(new BigDecimal("20.01")))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("80.00"));
    }

    @Test
    void debitCannotUseHeldMoneyEvenWhenTheBalanceCoversIt() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("80.00"));

        assertThatThrownBy(() -> ledgerAccount.debit(new BigDecimal("50.00")))
                .isInstanceOf(InsufficientFundsException.class);

        ledgerAccount.debit(new BigDecimal("20.00"));

        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo(new BigDecimal("80.00"));
    }

    @Test
    void creditHoldIsLimitedByTheMaximumBalance() {
        LedgerAccount creditLedger = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                new BigDecimal("1000.00")
        );
        creditLedger.debit(new BigDecimal("600.00"));
        creditLedger.hold(new BigDecimal("150.00"));

        assertThat(creditLedger.getAvailableToSpend()).contains(new BigDecimal("250.00"));

        assertThatThrownBy(() -> creditLedger.hold(new BigDecimal("250.01")))
                .isInstanceOf(CreditLimitExceededException.class)
                .hasMessage("Amount exceeds the available credit of 250.00");
    }

    @Test
    void repayingAnAssetLedgerIsNotLimitedByHolds() {
        LedgerAccount creditLedger = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                new BigDecimal("1000.00")
        );
        creditLedger.debit(new BigDecimal("100.00"));
        creditLedger.hold(new BigDecimal("50.00"));

        creditLedger.credit(new BigDecimal("100.00"));

        assertThat(creditLedger.getBalance()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void releaseHoldGivesBackWhatCanBeSpent() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("80.00"));

        ledgerAccount.releaseHold(new BigDecimal("30.00"));

        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("50.00"));
        assertThat(ledgerAccount.getAvailableToSpend()).contains(new BigDecimal("50.00"));
    }

    @Test
    void releasingMoreThanTheHeldAmountIsRejected() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("80.00"));

        assertThatThrownBy(() -> ledgerAccount.releaseHold(new BigDecimal("80.01")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Released amount exceeds the held amount");

        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("80.00"));
    }

    @Test
    void debitFromHoldReleasesTheWholeHoldAndDebitsOnlyTheDebitAmount() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("80.00"));

        BigDecimal balanceAfter = ledgerAccount.debitFromHold(new BigDecimal("80.00"), new BigDecimal("60.00"));

        assertThat(balanceAfter).isEqualByComparingTo(new BigDecimal("40.00"));
        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("0.00"));
        assertThat(ledgerAccount.getAvailableToSpend()).contains(new BigDecimal("40.00"));
    }

    @Test
    void debitFromHoldCanSpendTheWholeHoldWhenNothingElseIsLeft() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("100.00"));

        ledgerAccount.debitFromHold(new BigDecimal("100.00"), new BigDecimal("100.00"));

        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void debitFromHoldOverTheHeldAmountIsRejectedAndKeepsTheHold() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("50.00"));

        assertThatThrownBy(() -> ledgerAccount.debitFromHold(new BigDecimal("50.00"), new BigDecimal("50.01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Debit amount exceeds the held amount");

        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("50.00"));
    }

    @ParameterizedTest
    @CsvSource({
            ", Amount must not be null",
            "0, Amount must be greater than zero",
            "10.001, Amount must not have more than 2 decimal places"
    })
    void holdAndReleaseRejectInvalidAmount(BigDecimal amount, String message) {
        ledgerAccount.credit(new BigDecimal("100.00"));

        assertThatThrownBy(() -> ledgerAccount.hold(amount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);

        assertThatThrownBy(() -> ledgerAccount.releaseHold(amount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void closedAccountRejectsHold() {
        ledgerAccount.close(CLOSED_AT);

        assertThatThrownBy(() -> ledgerAccount.hold(new BigDecimal("10.00")))
                .isInstanceOf(AccountClosedException.class)
                .hasMessage("Account is closed");
    }

    @Test
    void accountWithActiveHoldsCannotClose() {
        LedgerAccount loanLedger = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        );
        loanLedger.hold(new BigDecimal("10.00"));

        assertThatThrownBy(() -> loanLedger.close(CLOSED_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ledger account cannot be closed with active holds");

        assertThat(loanLedger.getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void frozenAccountRejectsDebitAndHoldButStillTakesCredits() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.freeze();

        assertThatThrownBy(() -> ledgerAccount.debit(new BigDecimal("10.00")))
                .isInstanceOf(AccountFrozenException.class);

        assertThatThrownBy(() -> ledgerAccount.hold(new BigDecimal("10.00")))
                .isInstanceOf(AccountFrozenException.class);

        ledgerAccount.credit(new BigDecimal("50.00"));

        assertThat(ledgerAccount.getStatus()).isEqualTo(LedgerAccountStatus.FROZEN);
        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo(new BigDecimal("150.00"));
        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void debitCheckPassesOnlyForAnActiveAccount() {
        ledgerAccount.ensureCanDebit();

        ledgerAccount.freeze();
        assertThatThrownBy(ledgerAccount::ensureCanDebit)
                .isInstanceOf(AccountFrozenException.class);

        ledgerAccount.unfreeze();
        ledgerAccount.close(CLOSED_AT);
        assertThatThrownBy(ledgerAccount::ensureCanDebit)
                .isInstanceOf(AccountClosedException.class)
                .hasMessage("Account is closed");
    }

    @Test
    void holdPlacedBeforeTheFreezeCanStillBeDebitedOrReleased() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.hold(new BigDecimal("30.00"));
        ledgerAccount.hold(new BigDecimal("20.00"));
        ledgerAccount.freeze();

        ledgerAccount.debitFromHold(new BigDecimal("30.00"), new BigDecimal("25.00"));
        ledgerAccount.releaseHold(new BigDecimal("20.00"));

        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo(new BigDecimal("75.00"));
        assertThat(ledgerAccount.getHeldAmount()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void unfrozenAccountCanBeDebitedAgain() {
        ledgerAccount.credit(new BigDecimal("100.00"));
        ledgerAccount.freeze();

        ledgerAccount.unfreeze();
        ledgerAccount.debit(new BigDecimal("10.00"));

        assertThat(ledgerAccount.getStatus()).isEqualTo(LedgerAccountStatus.ACTIVE);
        assertThat(ledgerAccount.getBalance()).isEqualByComparingTo(new BigDecimal("90.00"));
    }

    @Test
    void frozenAccountCannotBeFrozenAgain() {
        ledgerAccount.freeze();

        assertThatThrownBy(ledgerAccount::freeze)
                .isInstanceOf(InvalidAccountStatusTransitionException.class)
                .hasMessage("Only active accounts can be frozen");
    }

    @Test
    void activeAccountCannotBeUnfrozen() {
        assertThatThrownBy(ledgerAccount::unfreeze)
                .isInstanceOf(InvalidAccountStatusTransitionException.class)
                .hasMessage("Only frozen accounts can be unfrozen");
    }

    @Test
    void closedAccountCannotBeFrozenOrUnfrozen() {
        ledgerAccount.close(CLOSED_AT);

        assertThatThrownBy(ledgerAccount::freeze)
                .isInstanceOf(AccountClosedException.class)
                .hasMessage("Account is closed");

        assertThatThrownBy(ledgerAccount::unfreeze)
                .isInstanceOf(AccountClosedException.class)
                .hasMessage("Account is closed");

        assertThat(ledgerAccount.getStatus()).isEqualTo(LedgerAccountStatus.CLOSED);
    }

    @Test
    void frozenAccountCannotClose() {
        ledgerAccount.freeze();

        assertThatThrownBy(() -> ledgerAccount.close(CLOSED_AT))
                .isInstanceOf(AccountFrozenException.class);

        assertThat(ledgerAccount.getStatus()).isEqualTo(LedgerAccountStatus.FROZEN);
    }

    @Test
    void closedAccountRejectsDebitFromHoldBeforeLookingAtTheHold() {
        ledgerAccount.close(CLOSED_AT);

        assertThatThrownBy(() -> ledgerAccount.debitFromHold(new BigDecimal("10.00"), new BigDecimal("10.00")))
                .isInstanceOf(AccountClosedException.class)
                .hasMessage("Account is closed");
    }

    @Test
    void theMaximumBalanceCanBeChangedAndFreesUpWhatCanBeSpent() {
        LedgerAccount creditLedger = boundedAssetAccount();
        creditLedger.debit(new BigDecimal("800.00"));

        creditLedger.changeMaxBalance(new BigDecimal("1500.5"));

        assertThat(creditLedger.getMaxBalance()).isEqualByComparingTo("1500.50");
        assertThat(creditLedger.getMaxBalance().scale()).isEqualTo(2);
        assertThat(creditLedger.getAvailableToSpend()).contains(new BigDecimal("700.50"));
    }

    @ParameterizedTest
    @CsvSource({
            ", Maximum balance must be greater than zero",
            "0, Maximum balance must be greater than zero",
            "10.001, Maximum balance must not have more than 2 decimal places"
    })
    void changingTheMaximumBalanceRejectsInvalidValues(BigDecimal newMaxBalance, String message) {
        LedgerAccount creditLedger = boundedAssetAccount();

        assertThatThrownBy(() -> creditLedger.changeMaxBalance(newMaxBalance))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    void anAccountWithoutAMaximumBalanceCannotGetOne() {
        assertThatThrownBy(() -> ledgerAccount.changeMaxBalance(new BigDecimal("100.00")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aClosedAccountsMaximumBalanceCannotBeChanged() {
        LedgerAccount creditLedger = boundedAssetAccount();
        creditLedger.close(CLOSED_AT);

        assertThatThrownBy(() -> creditLedger.changeMaxBalance(new BigDecimal("2000.00")))
                .isInstanceOf(AccountClosedException.class);
    }

    private LedgerAccount boundedAssetAccount() {
        return LedgerAccount.createNew(
                "33333333333333333333333333333333",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                new BigDecimal("1000.00")
        );
    }
}
