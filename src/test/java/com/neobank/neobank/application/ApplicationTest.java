package com.neobank.neobank.application;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.admin.Admin;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.loan.Loan;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ApplicationTest {

    private static final Instant SUBMITTED_AT = Instant.parse("2026-03-01T10:00:00Z");
    private static final Duration VALIDITY = Duration.ofDays(30);
    private static final Instant EXPIRES_AT = Instant.parse("2026-03-31T10:00:00Z");

    private final Customer customer = TestFixtures.customer("customer@example.com");
    private final Account account = Account.createNew(
            "12345678900987", "a".repeat(32), "Private Account", AccountType.CURRENT, customer, CurrencyCode.USD
    );
    private final Admin admin = mock(Admin.class);

    @Test
    void aNewApplicationIsPendingUntilItsExpiryTime() {
        LoanApplication application = loanApplication();

        assertThat(application.getExpiresAt()).isEqualTo(EXPIRES_AT);
        assertThat(application.getStatus(EXPIRES_AT.minusNanos(1))).isEqualTo(ApplicationStatus.PENDING);
        assertThat(application.getStatus(EXPIRES_AT)).isEqualTo(ApplicationStatus.EXPIRED);
    }

    @Test
    void cancellingAPendingApplicationRecordsWhen() {
        LoanApplication application = loanApplication();
        Instant now = SUBMITTED_AT.plusSeconds(60);

        application.cancel(now);

        assertThat(application.getStatus(now)).isEqualTo(ApplicationStatus.CANCELLED);
        assertThat(application.getDecidedAt()).isEqualTo(now);
        assertThat(application.getDecidedBy()).isNull();
    }

    @Test
    void anExpiredApplicationCanNeitherBeCancelledNorDecided() {
        LoanApplication application = loanApplication();
        Loan loan = loan();

        assertThatThrownBy(() -> application.cancel(EXPIRES_AT))
                .isInstanceOf(ApplicationNotPendingException.class);
        assertThatThrownBy(() -> application.decline(admin, "Too late", false, EXPIRES_AT))
                .isInstanceOf(ApplicationNotPendingException.class);
        assertThatThrownBy(() -> application.approve(admin, loan, EXPIRES_AT))
                .isInstanceOf(ApplicationNotPendingException.class);
        assertThat(application.getStatus(EXPIRES_AT)).isEqualTo(ApplicationStatus.EXPIRED);
    }

    @Test
    void aDecidedApplicationCannotBeDecidedAgain() {
        LoanApplication application = loanApplication();
        Instant now = SUBMITTED_AT.plusSeconds(60);
        application.approve(admin, loan(), now);

        assertThatThrownBy(() -> application.decline(admin, "Changed my mind", false, now))
                .isInstanceOf(ApplicationNotPendingException.class);
        assertThatThrownBy(() -> application.cancel(now))
                .isInstanceOf(ApplicationNotPendingException.class);
    }

    @Test
    void aDecidedApplicationStaysDecidedAfterItsExpiryTime() {
        LoanApplication application = loanApplication();
        application.cancel(SUBMITTED_AT.plusSeconds(60));

        assertThat(application.getStatus(EXPIRES_AT.plus(Duration.ofDays(1)))).isEqualTo(ApplicationStatus.CANCELLED);
    }

    @Test
    void decliningKeepsTheTrimmedReasonAndWhoDeclined() {
        LoanApplication application = loanApplication();
        Instant now = SUBMITTED_AT.plusSeconds(60);

        application.decline(admin, "  The account chosen for the payout has been closed.  ", true, now);

        assertThat(application.getStatus(now)).isEqualTo(ApplicationStatus.DECLINED);
        assertThat(application.getDeclineReason()).isEqualTo("The account chosen for the payout has been closed.");
        assertThat(application.isDeclinedAutomatically()).isTrue();
        assertThat(application.getDecidedBy()).isSameAs(admin);
        assertThat(application.getDecidedAt()).isEqualTo(now);
    }

    @Test
    void decliningWithoutAReasonIsRejected() {
        LoanApplication application = loanApplication();

        assertThatThrownBy(() -> application.decline(admin, "  ", false, SUBMITTED_AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(application.getStatus(SUBMITTED_AT)).isEqualTo(ApplicationStatus.PENDING);
    }

    @Test
    void approvingALoanApplicationLinksTheLoan() {
        LoanApplication application = loanApplication();
        Loan loan = loan();
        Instant now = SUBMITTED_AT.plusSeconds(60);

        application.approve(admin, loan, now);

        assertThat(application.getStatus(now)).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(application.getLoan()).isSameAs(loan);
        assertThat(application.getDecidedBy()).isSameAs(admin);
    }

    @Test
    void aLoanApplicationKeepsTheRateWhenApplyingAtFourDecimals() {
        assertThat(loanApplication().getAnnualInterestRate()).isEqualTo(new BigDecimal("0.0999"));
    }

    @Test
    void aCreditLimitIncreaseBelongsToTheCreditAccountsCustomer() {
        CreditAccount creditAccount = CreditAccount.createNew(
                "23456789012345", "b".repeat(32), customer, CurrencyCode.USD,
                new BigDecimal("5000.00"), new BigDecimal("0.2499"), LocalDate.of(2026, 1, 15)
        );

        CreditLimitIncrease increase = CreditLimitIncrease.createNew(
                "c".repeat(32), creditAccount, new BigDecimal("8000"), SUBMITTED_AT, VALIDITY
        );
        increase.approve(admin, new BigDecimal("7000"), SUBMITTED_AT);

        assertThat(increase.getCustomer()).isSameAs(customer);
        assertThat(increase.getRequestedCreditLimit()).isEqualTo(new BigDecimal("8000.00"));
        assertThat(increase.getApprovedCreditLimit()).isEqualTo(new BigDecimal("7000.00"));
    }

    @Test
    void aZeroValidityIsRejected() {
        assertThatThrownBy(() -> CreditCardApplication.createNew(
                "d".repeat(32), customer, CurrencyCode.USD, new BigDecimal("0.2499"), SUBMITTED_AT, Duration.ZERO
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private LoanApplication loanApplication() {
        return LoanApplication.createNew(
                "e".repeat(32), customer, account, account, new BigDecimal("10000"), 12, new BigDecimal("0.0999"), SUBMITTED_AT, VALIDITY
        );
    }

    private Loan loan() {
        return Loan.createNew(
                "f".repeat(32), "1".repeat(32), customer, account, account,
                new BigDecimal("10000.00"), new BigDecimal("0.0999"), 12, LocalDate.of(2026, 3, 1)
        );
    }
}
