package com.neobank.neobank.card.debit;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.AccountClosedException;
import com.neobank.neobank.ledger.AccountFrozenException;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.time.YearMonth;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DebitCardTest {

    @Test
    void validCreationPreservesFieldsAndFundingAccount() {
        String reference = "0123456789abcdef0123456789abcdef";
        String lastFourDigits = "1234";
        YearMonth expirationYearMonth = YearMonth.of(2029, 9);
        YearMonth currentYearMonth = YearMonth.of(2026, 9);
        Account fundingAccount = createAccount(AccountType.CURRENT);

        DebitCard debitCard = DebitCard.createNew(
                reference,
                lastFourDigits,
                expirationYearMonth,
                currentYearMonth,
                fundingAccount,
                TestCardLimits.generous()
        );

        assertThat(debitCard.getCardReference())
                .isEqualTo(reference);

        assertThat(debitCard.getLastFourDigits())
                .isEqualTo(lastFourDigits);

        assertThat(debitCard.getExpirationYearMonth())
                .isEqualTo(expirationYearMonth);

        assertThat(debitCard.getStatus())
                .isEqualTo(CardStatus.INACTIVE);

        assertThat(debitCard.getFundingAccount())
                .isSameAs(fundingAccount);
    }

    @ParameterizedTest
    @MethodSource("ineligibleFundingAccountsProvider")
    void ineligibleFundingAccountsAreRejected(
            Account fundingAccount,
            Class<? extends RuntimeException> exceptionType,
            String exceptionMessage
    ) {
        assertThatThrownBy(() -> DebitCard.createNew(
                "0123456789abcdef0123456789abcdef",
                "1234",
                YearMonth.of(2029, 9),
                YearMonth.of(2026, 9),
                fundingAccount,
                TestCardLimits.generous()
        ))
                .isInstanceOf(exceptionType)
                .hasMessage(exceptionMessage);
    }

    @Test
    void frozenOrClosedFundingAccountIsRejectedWithItsStatus() {
        Account frozenAccount = createAccount(AccountType.CURRENT);
        frozenAccount.getLedgerAccount().freeze();

        Account closedAccount = createAccount(AccountType.CURRENT);
        closedAccount.getLedgerAccount().close(Instant.parse("2026-06-15T14:30:00Z"));

        assertThatThrownBy(() -> issueOn(frozenAccount)).isInstanceOf(AccountFrozenException.class);
        assertThatThrownBy(() -> issueOn(closedAccount)).isInstanceOf(AccountClosedException.class);
    }

    static Stream<Arguments> ineligibleFundingAccountsProvider() {
        return Stream.of(
                Arguments.of(
                        null,
                        IllegalArgumentException.class,
                        "Account cannot be null"
                ),
                Arguments.of(
                        createAccount(AccountType.SAVINGS),
                        InvalidFundingAccountException.class,
                        "Debit cards can only be funded by a current account"
                )
        );
    }

    private static DebitCard issueOn(Account fundingAccount) {
        return DebitCard.createNew(
                "0123456789abcdef0123456789abcdef",
                "1234",
                YearMonth.of(2029, 9),
                YearMonth.of(2026, 9),
                fundingAccount,
                TestCardLimits.generous()
        );
    }

    private static Account createAccount(AccountType accountType) {
        Customer customer = Customer.createNew(
                "customer@example.com",
                "{bcrypt}encoded-password",
                "Ada Lovelace"
        );

        return Account.createNew(
                "12345678901234",
                "abcdef0123456789abcdef0123456789",
                "Primary account",
                accountType,
                customer,
                CurrencyCode.TRY
        );
    }
}
