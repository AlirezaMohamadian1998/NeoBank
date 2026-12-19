package com.neobank.neobank.loan;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.loan.dto.LoanRepaymentAccountChangeRequest;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoanRepaymentAccountIntegrationTest extends TransactionApiIntegrationTestSupport {

    private Loan loan;

    @BeforeEach
    void saveLoan() {
        loan = loanRepository.save(Loan.createNew(
                "a".repeat(32),
                "b".repeat(32),
                customer,
                account,
                account,
                new BigDecimal("20000.00"),
                new BigDecimal("0.4499"),
                12,
                LocalDate.of(2026, 1, 15)
        ));
    }

    @Test
    void ownerCanMoveCollectionToAnotherCurrentAccount() throws Exception {
        Account newAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));

        changeRepaymentAccount(loan.getLoanReference(), newAccount.getAccountNumber(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repaymentAccountNumber").value(newAccount.getAccountNumber()))
                .andExpect(jsonPath("$.disbursementAccountNumber").value(account.getAccountNumber()));

        transactionTemplate.executeWithoutResult(status ->
                assertThat(loanRepository.findById(loan.getId()).orElseThrow().getRepaymentAccount().getId())
                        .isEqualTo(newAccount.getId()));
        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.LOAN_REPAYMENT_ACCOUNT_CHANGED);
            assertThat(event.getTargetReference()).isEqualTo(loan.getLoanReference());
            assertThat(objectMapper.readTree(event.getDetails())).isEqualTo(objectMapper.readTree(
                    "{\"from\": \"" + account.getAccountNumber() + "\", \"to\": \"" + newAccount.getAccountNumber() + "\"}"));
        });
    }

    @Test
    void savingsAccountIsRejected() throws Exception {
        Account savings = accountRepository.save(Account.createNew(
                "12345678900988",
                "c".repeat(32),
                "Savings",
                AccountType.SAVINGS,
                customer,
                CurrencyCode.TRY
        ));

        changeRepaymentAccount(loan.getLoanReference(), savings.getAccountNumber(), customer.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid repayment account"));
        assertThat(auditEventRepository.count()).isZero();
    }

    @Test
    void frozenAccountIsRejected() throws Exception {
        Account frozenAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        freezeAndSave(frozenAccount.getLedgerAccount());

        changeRepaymentAccount(loan.getLoanReference(), frozenAccount.getAccountNumber(), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));
    }

    @Test
    void closedAccountIsRejected() throws Exception {
        Account closedAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        Account payoutAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900989", "d".repeat(32), customer, CurrencyCode.TRY));
        closeAndSave(closedAccount, payoutAccount);

        changeRepaymentAccount(loan.getLoanReference(), closedAccount.getAccountNumber(), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));
    }

    @Test
    void accountInAnotherCurrencyIsRejected() throws Exception {
        Account dollarAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.USD));

        changeRepaymentAccount(loan.getLoanReference(), dollarAccount.getAccountNumber(), customer.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid repayment account"));
    }

    @Test
    void anotherCustomersAccountIsNotFound() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        Account otherAccount = accountRepository.save(
                TestFixtures.currentAccount("98765432100123", "c".repeat(32), otherCustomer, CurrencyCode.TRY));

        changeRepaymentAccount(loan.getLoanReference(), otherAccount.getAccountNumber(), customer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Account not found"));
    }

    @Test
    void anotherCustomersLoanIsNotFound() throws Exception {
        Customer otherCustomer = customerRepository.save(TestFixtures.customer("other@example.com"));
        Account otherAccount = accountRepository.save(
                TestFixtures.currentAccount("98765432100123", "c".repeat(32), otherCustomer, CurrencyCode.TRY));

        changeRepaymentAccount(loan.getLoanReference(), otherAccount.getAccountNumber(), otherCustomer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Loan not found"));
    }

    @Test
    void paidOffLoanIsRejected() throws Exception {
        loan.getLedgerAccount().close(Instant.now());
        ledgerAccountRepository.save(loan.getLedgerAccount());

        changeRepaymentAccount(loan.getLoanReference(), account.getAccountNumber(), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Loan paid off"));
    }

    private ResultActions changeRepaymentAccount(String loanReference, String accountNumber, String email) throws Exception {
        return mockMvc.perform(put("/api/loans/{loanReference}/repayment-account", loanReference)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoanRepaymentAccountChangeRequest(accountNumber)))
                .with(user(email)).with(csrf()));
    }
}
