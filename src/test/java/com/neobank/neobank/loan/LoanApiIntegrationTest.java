package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.customer.Customer;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class LoanApiIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Autowired
    private MutableClock mutableClock;

    @BeforeEach
    void fixToday() {
        mutableClock.setInstant(Instant.parse("2026-04-15T10:00:00Z"));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void ownerSeesTheLoanWithoutItsSchedule() throws Exception {
        Loan loan = loanRepository.save(loan("a".repeat(32), "b".repeat(32), customer, account, LocalDate.of(2026, 1, 15), 12));

        mockMvc.perform(get("/api/loans/{loanReference}", loan.getLoanReference())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loanReference").value(loan.getLoanReference()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.principal").value(20000.00))
                .andExpect(jsonPath("$.annualInterestRate").value(0.4499))
                .andExpect(jsonPath("$.termMonths").value(12))
                .andExpect(jsonPath("$.installmentAmount").value(loan.getInstallmentAmount().doubleValue()))
                .andExpect(jsonPath("$.outstandingPrincipal").value(0.00))
                .andExpect(jsonPath("$.nextDueDate").value("2026-02-15"))
                .andExpect(jsonPath("$.overdue").value(true))
                .andExpect(jsonPath("$.disbursementAccountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.repaymentAccountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.installments").doesNotExist());
    }

    @Test
    void ownerSeesTheScheduleWithStatusesInPagesOfTwelve() throws Exception {
        Loan loan = loanRepository.save(loan("a".repeat(32), "b".repeat(32), customer, account, LocalDate.of(2026, 1, 15), 24));

        mockMvc.perform(get("/api/loans/{loanReference}/installments", loan.getLoanReference())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(12))
                .andExpect(jsonPath("$.content[0].installmentNumber").value(1))
                .andExpect(jsonPath("$.content[0].dueDate").value("2026-02-15"))
                .andExpect(jsonPath("$.content[0].status").value("OVERDUE"))
                .andExpect(jsonPath("$.content[0].daysLate").value(59))
                .andExpect(jsonPath("$.content[0].paidOn").doesNotExist())
                .andExpect(jsonPath("$.content[1].status").value("OVERDUE"))
                .andExpect(jsonPath("$.content[2].dueDate").value("2026-04-15"))
                .andExpect(jsonPath("$.content[2].status").value("DUE"))
                .andExpect(jsonPath("$.content[2].daysLate").doesNotExist())
                .andExpect(jsonPath("$.content[3].status").value("SCHEDULED"))
                .andExpect(jsonPath("$.content[11].installmentNumber").value(12))
                .andExpect(jsonPath("$.page.totalElements").value(24))
                .andExpect(jsonPath("$.page.totalPages").value(2));

        mockMvc.perform(get("/api/loans/{loanReference}/installments", loan.getLoanReference())
                        .param("page", "1")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(12))
                .andExpect(jsonPath("$.content[0].installmentNumber").value(13))
                .andExpect(jsonPath("$.content[11].installmentNumber").value(24))
                .andExpect(jsonPath("$.content[11].dueDate").value("2028-01-15"));
    }

    @Test
    void termsShowTheLimitsRatesAndFeesOfANewLoanInEachCurrency() throws Exception {
        String turkishLira = "$.currencies[?(@.currency == 'TRY')]";

        mockMvc.perform(get("/api/loans/terms")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minTermMonths").value(6))
                .andExpect(jsonPath("$.maxTermMonths").value(60))
                .andExpect(jsonPath("$.lateFeeGraceDays").value(5))
                .andExpect(jsonPath("$.penaltyInterestMargin").value(0.05))
                .andExpect(jsonPath("$.currencies.length()").value(CurrencyCode.values().length))
                .andExpect(jsonPath(turkishLira + ".minPrincipal").value(15000.00))
                .andExpect(jsonPath(turkishLira + ".maxPrincipal").value(1500000.00))
                .andExpect(jsonPath(turkishLira + ".lateFee").value(750.00))
                .andExpect(jsonPath(turkishLira + ".rateBands[*].maxTermMonths").value(contains(12, 36, 60)))
                .andExpect(jsonPath(turkishLira + ".rateBands[*].annualInterestRate").value(contains(0.4499, 0.4999, 0.5499)))
                .andExpect(jsonPath("$.currencies[?(@.currency == 'USD')].maxPrincipal").value(50000.00))
                .andExpect(content().string(containsString("\"minPrincipal\":15000.00,")))
                .andExpect(content().string(containsString("\"lateFee\":750.00,")));
    }

    @Test
    void customerCannotSeeAnotherCustomersSchedule() throws Exception {
        Loan loan = loanRepository.save(loan("a".repeat(32), "b".repeat(32), customer, account, LocalDate.of(2026, 4, 15), 12));

        mockMvc.perform(get("/api/loans/{loanReference}/installments", loan.getLoanReference())
                        .with(user("other@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Loan not found"));

        mockMvc.perform(get("/api/loans/{loanReference}/installments", "c".repeat(32))
                        .with(user(customer.getEmail())))
                .andExpect(status().isNotFound());
    }

    @Test
    void customerCannotSeeAnotherCustomersLoan() throws Exception {
        Loan loan = loanRepository.save(loan("a".repeat(32), "b".repeat(32), customer, account, LocalDate.of(2026, 4, 15), 12));

        mockMvc.perform(get("/api/loans/{loanReference}", loan.getLoanReference())
                        .with(user("other@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Loan not found"));
    }

    @Test
    void unknownLoanIsNotFound() throws Exception {
        mockMvc.perform(get("/api/loans/{loanReference}", "c".repeat(32))
                        .with(user(customer.getEmail())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Loan not found"));
    }

    @Test
    void listShowsOnlyTheCustomersOwnLoansNewestFirst() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        Account otherAccount = accountRepository.save(
                TestFixtures.currentAccount("98765432100123", "d".repeat(32), otherCustomer, CurrencyCode.TRY));

        loanRepository.save(loan("1".repeat(32), "e".repeat(32), customer, account, LocalDate.of(2026, 1, 15), 12));
        loanRepository.save(loan("2".repeat(32), "f".repeat(32), otherCustomer, otherAccount, LocalDate.of(2026, 4, 15), 12));
        loanRepository.save(loan("3".repeat(32), "0".repeat(32), customer, account, LocalDate.of(2026, 4, 15), 12));

        mockMvc.perform(get("/api/loans")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].loanReference").value("3".repeat(32)))
                .andExpect(jsonPath("$.content[0].overdue").value(false))
                .andExpect(jsonPath("$.content[0].nextDueDate").value("2026-05-15"))
                .andExpect(jsonPath("$.content[0].installments").doesNotExist())
                .andExpect(jsonPath("$.content[1].loanReference").value("1".repeat(32)))
                .andExpect(jsonPath("$.content[1].overdue").value(true))
                .andExpect(jsonPath("$.page.totalElements").value(2));
    }

    private static Loan loan(String loanReference, String ledgerReference, Customer owner, Account account, LocalDate disbursedOn, int termMonths) {
        return Loan.createNew(
                loanReference,
                ledgerReference,
                owner,
                account,
                account,
                new BigDecimal("20000.00"),
                new BigDecimal("0.4499"),
                termMonths,
                disbursedOn
        );
    }
}
