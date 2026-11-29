package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanInstallmentTest {

    private final LoanInstallment firstInstallment = loanDisbursedOn(LocalDate.of(2026, 1, 15))
            .getInstallments()
            .getFirst();

    @ParameterizedTest
    @CsvSource({
            "2026-02-14, SCHEDULED",
            "2026-02-15, DUE",
            "2026-02-16, OVERDUE"
    })
    void unpaidInstallmentStatusFollowsItsDueDate(LocalDate today, LoanInstallmentStatus expectedStatus) {
        assertThat(firstInstallment.getDueDate()).isEqualTo(LocalDate.of(2026, 2, 15));
        assertThat(firstInstallment.getStatus(today)).isEqualTo(expectedStatus);
    }

    @Test
    void amountIsPrincipalPlusInterest() {
        assertThat(firstInstallment.getAmount())
                .isEqualTo(firstInstallment.getPrincipalAmount().add(firstInstallment.getInterestAmount()));
    }

    @Test
    void statusNeedsToday() {
        assertThatThrownBy(() -> firstInstallment.getStatus(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Today must not be null");
    }

    private static Loan loanDisbursedOn(LocalDate disbursedOn) {
        Customer customer = TestFixtures.customer("customer@example.com");
        Account account = TestFixtures.currentAccount("12345678900987", "c".repeat(32), customer, CurrencyCode.USD);

        return Loan.createNew(
                "a".repeat(32),
                "b".repeat(32),
                customer,
                account,
                account,
                new BigDecimal("10000.00"),
                new BigDecimal("0.12"),
                12,
                disbursedOn
        );
    }
}
