package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.ledger.LedgerAccountType;
import com.neobank.neobank.loan.dto.LoanApplicationRequest;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 10,000 USD over 12 months at 9.99%: installments of 879.11, the first with 83.25 interest.
@Import(MutableClockConfiguration.class)
class LoanPayoffIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private LoanService loanService;

    @Autowired
    private LoanCollectionJob loanCollectionJob;

    private Account usdAccount;

    private String loanReference;

    @BeforeEach
    void applyForALoan() {
        usdAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.USD));

        today("2026-01-15T10:00:00Z");

        loanReference = loanService.applyForLoan(
                new LoanApplicationRequest(new BigDecimal("10000.00"), 12, usdAccount.getAccountNumber(), usdAccount.getAccountNumber()),
                customer.getEmail(),
                "9".repeat(32)
        ).loanReference();
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void quoteChargesTheCurrentPeriodsInterestInFull() throws Exception {
        today("2026-01-20T10:00:00Z");

        quotePayoff(customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quoteId").isNotEmpty())
                .andExpect(jsonPath("$.loanReference").value(loanReference))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.overdueAmount").value(0.00))
                .andExpect(jsonPath("$.lateFees").value(0.00))
                .andExpect(jsonPath("$.penaltyInterest").value(0.00))
                .andExpect(jsonPath("$.currentInstallmentAmount").value(879.11))
                .andExpect(jsonPath("$.remainingPrincipalAfterInstallments").value(9204.14))
                .andExpect(jsonPath("$.payoffAmount").value(10083.25))
                .andExpect(jsonPath("$.expiresAt").value("2026-01-21T00:00:00Z"));
    }

    @Test
    void quoteIncludesOverdueInstallmentsWithTheirLateFeeAndPenaltyInterest() throws Exception {
        today("2026-02-25T10:00:00Z");

        // #1 is 10 days overdue: 879.11 × 14.99% ÷ 365 × 10 = 3.61; #2 (76.62 interest) is the current one.
        quotePayoff(customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overdueAmount").value(879.11))
                .andExpect(jsonPath("$.lateFees").value(25.00))
                .andExpect(jsonPath("$.penaltyInterest").value(3.61))
                .andExpect(jsonPath("$.currentInstallmentAmount").value(879.11))
                .andExpect(jsonPath("$.remainingPrincipalAfterInstallments").value(8401.65))
                .andExpect(jsonPath("$.payoffAmount").value(10188.48));
    }

    @Test
    void quoteOnADueDateChargesNothingOfTheNextPeriod() throws Exception {
        today("2026-02-15T10:00:00Z");

        quotePayoff(customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overdueAmount").value(0.00))
                .andExpect(jsonPath("$.currentInstallmentAmount").value(879.11))
                .andExpect(jsonPath("$.remainingPrincipalAfterInstallments").value(9204.14))
                .andExpect(jsonPath("$.payoffAmount").value(10083.25));
    }

    @Test
    void paidOffLoanCannotBeQuoted() throws Exception {
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.INTEREST_INCOME,
                LedgerAccount.createNew("9d3c8a21d9e64b5fa2c17e9084bd6d34", LedgerAccountType.INCOME, CurrencyCode.USD)
        ));
        internalAccountRepository.save(InternalAccount.createNew(
                InternalAccountPurpose.FEE_INCOME,
                LedgerAccount.createNew("5b1e7c42a8f34d0c9e6a2b8d4f7c1e93", LedgerAccountType.INCOME, CurrencyCode.USD)
        ));
        creditAndSave(accountRepository.findByAccountNumber(usdAccount.getAccountNumber()).orElseThrow(), new BigDecimal("10000.00"));

        today("2027-01-15T00:30:00Z");
        loanCollectionJob.collectDueInstallments();

        quotePayoff(customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Loan paid off"));
    }

    @Test
    void anotherCustomersLoanIsNotFound() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        today("2026-01-20T10:00:00Z");

        quotePayoff(otherCustomer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Loan not found"));
    }

    private ResultActions quotePayoff(String email) throws Exception {
        return mockMvc.perform(post("/api/loans/{loanReference}/payoff-quotes", loanReference)
                .with(jwt().jwt(jwt -> jwt.subject(email))));
    }

    private void today(String instant) {
        mutableClock.setInstant(Instant.parse(instant));
    }
}
